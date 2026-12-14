package com.auction.system.ai;

import com.auction.system.common.ApiException;
import com.auction.system.domain.Auction;
import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.Category;
import com.auction.system.domain.ItemCondition;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.BidRepository;
import com.auction.system.repo.WatchRepository;
import com.auction.system.security.AuthUser;
import com.auction.system.service.AuctionService;
import com.auction.system.service.FileStorageService;
import com.auction.system.service.ViewMapper;
import com.auction.system.web.dto.Views;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Marketplace AI features on Gemini, each with a deterministic fallback. */
@Service
@RequiredArgsConstructor
public class AiService {
    private final GeminiClient gemini;
    private final AuctionRepository auctions;
    private final BidRepository bids;
    private final WatchRepository watches;
    private final AuctionService auctionService;
    private final FileStorageService files;
    private final ViewMapper views;

    // ------------------------------------------------------------------ listing assistant (vision)

    public Map<String, Object> listingAssist(MultipartFile image, String hint) {
        FileStorageService.Stored stored = image == null || image.isEmpty() ? null : files.store(image);
        Map<String, Object> out = new LinkedHashMap<>();
        if (stored != null) out.put("imageUrl", stored.url());
        List<ObjectNode> parts = new ArrayList<>();
        if (stored != null) parts.add(gemini.image(stored.mime(), stored.bytes()));
        parts.add(gemini.text("Seller's note: " + (hint == null || hint.isBlank() ? "(none)" : hint.trim())
                + "\nDraft a listing for this item for an Indian auction marketplace. Prices in INR."));
        if (stored == null && (hint == null || hint.isBlank())) throw ApiException.badRequest("EMPTY", "Add a photo or a short description");
        var ai = gemini.json("You write accurate, appealing auction listings. Identify the item from the photo when given. "
                + "Never invent specs you can't see or weren't told; describe visible wear honestly.", parts, AiSchemas.LISTING, 0.4);
        if (ai.isPresent()) {
            JsonNode j = ai.get();
            out.put("title", j.path("title").asText());
            out.put("description", j.path("description").asText());
            out.put("category", j.path("category").asText("OTHER"));
            out.put("condition", j.path("condition").asText("GOOD"));
            out.put("tags", strings(j.path("tags")));
            out.put("highlights", strings(j.path("highlights")));
            out.put("suggestedStartingPrice", round(j.path("suggestedStartingPrice").asDouble(0)));
            out.put("estimatedValue", round(j.path("estimatedValue").asDouble(0)));
            out.put("confidence", j.path("confidence").asDouble(0.5));
            out.put("source", "gemini");
        } else {
            String h = hint == null ? "" : hint.trim();
            Category cat = guessCategory(h);
            out.put("title", h.isBlank() ? "" : capitalize(h.length() > 90 ? h.substring(0, 90) : h));
            out.put("description", h.isBlank() ? "" : capitalize(h) + ". In the condition shown in the photos. Ask questions before bidding.");
            out.put("category", cat.name());
            out.put("condition", "GOOD");
            out.put("tags", tagsFrom(h));
            out.put("highlights", List.of());
            BigDecimal median = medianSold(cat, h);
            out.put("suggestedStartingPrice", median == null ? null : round(median.doubleValue() * 0.5));
            out.put("estimatedValue", median == null ? null : round(median.doubleValue()));
            out.put("confidence", 0.2);
            out.put("source", "heuristic");
        }
        return out;
    }

    // ------------------------------------------------------------------ price estimate

    public Map<String, Object> estimateForAuction(UUID id) {
        Auction a = auctionService.require(id);
        if (a.getStatus() == AuctionStatus.PENDING_REVIEW || a.getStatus() == AuctionStatus.REJECTED) throw ApiException.notFound("Auction");
        return estimate(a.getTitle(), a.getCategory(), a.getCondition(), a.getDescription(), a.getId(), a);
    }

    /** Builds a Postgres to_tsquery that matches any distinct word of the text, e.g. "sony | wh | 1000xm5". */
    static String anyOf(String text) {
        if (text == null) return "";
        return java.util.Arrays.stream(text.toLowerCase(java.util.Locale.ROOT).split("[^a-z0-9]+"))
                .filter(w -> w.length() >= 2)
                .distinct()
                .limit(12)
                .collect(java.util.stream.Collectors.joining(" | "));
    }

    private static final java.util.regex.Pattern CONDITION_WORDS = java.util.regex.Pattern.compile(
            "(?i)\\b(new|sealed|unused|mint|like new|used|pre-?owned|refurbished|second ?hand|condition|fair|good)\\b");

    public Map<String, Object> estimateDraft(String title, String category, String condition, String description) {
        return estimate(title, Category.parse(category), parseCondition(condition), description, UUID.randomUUID(), null);
    }

    private Map<String, Object> estimate(String title, Category cat, ItemCondition cond, String description, UUID exclude, Auction live) {
        String terms = anyOf(title);
        // Best text matches first; a match from another category is not a fair comparison.
        List<Auction> comps = new ArrayList<>(terms.isEmpty() ? List.of()
                : auctions.soldSimilar(terms, exclude).stream().filter(c -> c.getCategory() == cat).toList());
        if (comps.size() < 4) {
            for (Auction c : auctions.soldInCategory(cat, exclude, PageRequest.of(0, 12))) {
                if (comps.stream().noneMatch(x -> x.getId().equals(c.getId()))) comps.add(c);
            }
        }
        List<Map<String, Object>> compViews = comps.stream().limit(6).map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getId());
            m.put("title", c.getTitle());
            m.put("finalPrice", c.getFinalPrice());
            m.put("condition", c.getCondition().name());
            m.put("endedAt", c.getEndTime());
            m.put("imageUrl", c.getImageUrls().isEmpty() ? null : c.getImageUrls().get(0));
            return m;
        }).toList();

        StringBuilder facts = new StringBuilder("Item: " + title + "\nCategory: " + cat.label() + "\nCondition: " + cond.name());
        if (description != null) facts.append("\nDescription: ").append(description.length() > 800 ? description.substring(0, 800) : description);
        if (live != null) facts.append("\nLive auction: current price ").append(live.getCurrentPrice()).append(", ")
                .append(live.getBidCount()).append(" bids, ").append(live.getWatchCount()).append(" watchers");
        facts.append("\nComparable sales on this marketplace:");
        if (compViews.isEmpty()) facts.append(" none yet");
        for (Map<String, Object> c : compViews) {
            facts.append("\n- ").append(c.get("title")).append(" (").append(c.get("condition")).append(") sold for INR ").append(c.get("finalPrice"));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("comparables", compViews);
        var ai = gemini.json("You are a pricing analyst for an Indian online auction marketplace. Estimate the likely final "
                + "hammer price in INR. Weigh the marketplace's comparable sales heavily when they are relevant; otherwise use your "
                + "knowledge of Indian resale prices. Keep the range realistic (high <= 2x low).", List.of(gemini.text(facts.toString())),
                AiSchemas.ESTIMATE, 0.2);
        if (ai.isPresent()) {
            JsonNode j = ai.get();
            out.put("low", round(j.path("low").asDouble()));
            out.put("high", round(j.path("high").asDouble()));
            out.put("suggested", round(j.path("suggested").asDouble()));
            out.put("confidence", j.path("confidence").asDouble(0.5));
            out.put("rationale", j.path("rationale").asText());
            out.put("tips", strings(j.path("tips")));
            out.put("source", "gemini");
            return out;
        }
        List<BigDecimal> prices = comps.stream().map(Auction::getFinalPrice).filter(p -> p != null).sorted().toList();
        BigDecimal mid = prices.isEmpty() ? (live != null ? live.getCurrentPrice().multiply(BigDecimal.valueOf(1.3)) : null)
                : prices.get(prices.size() / 2);
        if (mid == null) {
            out.put("source", "heuristic");
            out.put("rationale", "Not enough sales data yet to estimate this item.");
            return out;
        }
        double factor = switch (cond) { case NEW -> 1.15; case LIKE_NEW -> 1.05; case GOOD -> 1.0; case FAIR -> 0.8; case FOR_PARTS -> 0.45; };
        double m = mid.doubleValue() * factor;
        out.put("low", round(m * 0.8));
        out.put("high", round(m * 1.2));
        out.put("suggested", round(m));
        out.put("confidence", prices.size() >= 5 ? 0.6 : 0.35);
        out.put("rationale", prices.isEmpty() ? "Based on bidding so far." : "Median of " + prices.size()
                + " comparable sales, adjusted for condition.");
        out.put("tips", List.of());
        out.put("source", "heuristic");
        return out;
    }

    // ------------------------------------------------------------------ natural-language search

    public Map<String, Object> search(String query, AuthUser viewer) {
        Map<String, Object> filters = new LinkedHashMap<>();
        String explanation;
        String source;
        var ai = gemini.json("Turn a shopper's request on an Indian auction marketplace into search filters. Prices are INR; "
                + "'k' means thousand and 'lakh' means 100000. Put only product keywords in q. Today's sort default is 'ending'. "
                + "Set condition only when the shopper names one (new, sealed, like new, used, refurbished); words like vintage or classic are keywords, not conditions.",
                List.of(gemini.text(query)), AiSchemas.SEARCH, 0.0);
        if (ai.isPresent()) {
            JsonNode j = ai.get();
            if (j.hasNonNull("q") && !j.get("q").asText().isBlank()) filters.put("q", j.get("q").asText());
            if (j.hasNonNull("category")) filters.put("category", j.get("category").asText());
            if (filters.containsKey("q") && filters.containsKey("category")) {
                // "sneakers" as a keyword on top of the Sneakers category only hides items that don't repeat the word.
                String kw = ((String) filters.get("q")).toLowerCase(java.util.Locale.ROOT).replaceAll("s$", "");
                Category c = Category.parse((String) filters.get("category"));
                String label = c.label().toLowerCase(java.util.Locale.ROOT).replaceAll("s$", "");
                if (kw.equals(label) || kw.equals(c.name().toLowerCase(java.util.Locale.ROOT).replaceAll("s$", ""))) filters.remove("q");
            }
            if (j.hasNonNull("minPrice") && j.get("minPrice").asDouble() > 0) filters.put("minPrice", j.get("minPrice").decimalValue());
            if (j.hasNonNull("maxPrice") && j.get("maxPrice").asDouble() > 0) filters.put("maxPrice", j.get("maxPrice").decimalValue());
            if (j.hasNonNull("condition") && CONDITION_WORDS.matcher(query).find()) filters.put("condition", j.get("condition").asText());
            if (j.hasNonNull("endingWithinHours") && j.get("endingWithinHours").asInt() > 0) filters.put("endingWithinHours", j.get("endingWithinHours").asInt());
            filters.put("sort", j.path("sort").asText("ending"));
            explanation = j.path("explanation").asText();
            source = "gemini";
        } else {
            parseHeuristic(query, filters);
            explanation = "Searching for " + filters;
            source = "heuristic";
        }
        var params = new AuctionService.SearchParams((String) filters.get("q"), (String) filters.get("category"), "ACTIVE",
                (BigDecimal) filters.get("minPrice"), (BigDecimal) filters.get("maxPrice"), (Integer) filters.get("endingWithinHours"),
                (String) filters.get("condition"), null, (String) filters.get("sort"), 0, 24, null);
        var page = auctionService.search(params, viewer);
        if (page.total() == 0 && filters.containsKey("q") && (filters.containsKey("category") || filters.containsKey("maxPrice"))) {
            // Keywords can be too narrow; relax to the structured filters.
            params = new AuctionService.SearchParams(null, params.category(), "ACTIVE", params.minPrice(), params.maxPrice(),
                    params.endingWithinHours(), params.condition(), null, params.sort(), 0, 24, null);
            page = auctionService.search(params, viewer);
            filters.remove("q");
            explanation = explanation + " (showing close matches)";
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("filters", filters);
        out.put("explanation", explanation);
        out.put("source", source);
        out.put("results", page);
        return out;
    }

    private static final Pattern UNDER = Pattern.compile("(?:under|below|less than|upto|up to|max|<)\\s*(?:rs\\.?|inr|₹)?\\s*([\\d,.]+)\\s*(k|lakh|lakhs|l)?");
    private static final Pattern OVER = Pattern.compile("(?:over|above|more than|min|>)\\s*(?:rs\\.?|inr|₹)?\\s*([\\d,.]+)\\s*(k|lakh|lakhs|l)?");

    static void parseHeuristic(String query, Map<String, Object> f) {
        String q = query.toLowerCase(Locale.ROOT);
        Matcher m = UNDER.matcher(q);
        if (m.find()) { f.put("maxPrice", amount(m.group(1), m.group(2))); q = q.replace(m.group(), " "); }
        m = OVER.matcher(q);
        if (m.find()) { f.put("minPrice", amount(m.group(1), m.group(2))); q = q.replace(m.group(), " "); }
        if (q.contains("ending soon") || q.contains("ends soon") || q.contains("today")) {
            f.put("endingWithinHours", 24);
            q = q.replace("ending soon", " ").replace("ends soon", " ").replace("today", " ");
        }
        if (q.contains("cheap")) f.put("sort", "price_asc");
        Category c = guessCategory(q);
        if (c != Category.OTHER) f.put("category", c.name());
        if (q.contains("new") && !q.contains("like new")) f.put("condition", "NEW");
        String kw = q.replaceAll("\\b(show|me|find|i want|looking for|a|an|the|some|for|with|in|items?|auctions?|cheap|good|condition|new|used)\\b", " ")
                .replaceAll("\\s+", " ").trim();
        if (!kw.isBlank()) f.put("q", kw);
        f.putIfAbsent("sort", "ending");
    }

    private static BigDecimal amount(String digits, String unit) {
        BigDecimal v = new BigDecimal(digits.replace(",", ""));
        if (unit != null) v = v.multiply(BigDecimal.valueOf(unit.startsWith("k") ? 1_000 : 100_000));
        return v;
    }

    private static final Map<Category, List<String>> KEYWORDS = new EnumMap<>(Category.class);
    static {
        KEYWORDS.put(Category.ELECTRONICS, List.of("phone", "iphone", "laptop", "macbook", "ipad", "tablet", "headphone", "airpods", "tv", "speaker", "pixel", "samsung", "earbuds"));
        KEYWORDS.put(Category.WATCHES, List.of("watch", "rolex", "omega", "seiko", "casio", "chronograph", "g-shock"));
        KEYWORDS.put(Category.SNEAKERS, List.of("sneaker", "jordan", "yeezy", "nike", "adidas", "dunk", "shoes"));
        KEYWORDS.put(Category.FASHION, List.of("jacket", "bag", "handbag", "shirt", "dress", "hoodie", "saree", "denim"));
        KEYWORDS.put(Category.GAMING, List.of("ps5", "playstation", "xbox", "nintendo", "switch", "console", "gpu", "rtx", "gaming"));
        KEYWORDS.put(Category.CAMERAS, List.of("camera", "lens", "dslr", "mirrorless", "canon", "nikon", "sony a7", "fujifilm", "leica", "gopro"));
        KEYWORDS.put(Category.COLLECTIBLES, List.of("card", "pokemon", "coin", "stamp", "figure", "lego", "vintage", "comic"));
        KEYWORDS.put(Category.ART, List.of("painting", "art", "canvas", "print", "sculpture", "sketch"));
        KEYWORDS.put(Category.JEWELRY, List.of("ring", "necklace", "gold", "diamond", "silver", "bracelet", "earring"));
        KEYWORDS.put(Category.MUSIC, List.of("guitar", "piano", "keyboard", "vinyl", "record", "synth", "drum", "amp"));
        KEYWORDS.put(Category.SPORTS, List.of("bat", "cricket", "football", "cycle", "bicycle", "racket", "golf", "gym"));
        KEYWORDS.put(Category.VEHICLES, List.of("bike", "motorcycle", "car", "scooter", "royal enfield", "helmet"));
        KEYWORDS.put(Category.BOOKS, List.of("book", "novel", "first edition", "manga"));
        KEYWORDS.put(Category.HOME, List.of("chair", "lamp", "sofa", "table", "decor", "furniture", "coffee machine"));
    }

    static Category guessCategory(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        for (var e : KEYWORDS.entrySet()) for (String k : e.getValue()) if (t.contains(k)) return e.getKey();
        return Category.OTHER;
    }

    // ------------------------------------------------------------------ recommendations

    public Map<String, Object> recommendations(AuthUser me) {
        Map<Category, Double> affinity = new EnumMap<>(Category.class);
        List<Double> prices = new ArrayList<>();
        Set<UUID> seen = new LinkedHashSet<>(bids.auctionIdsBidOnBy(me.id()));
        watches.findByUserIdOrderByCreatedAtDesc(me.id()).forEach(w -> seen.add(w.getAuctionId()));
        for (Auction a : auctions.findAllById(seen)) {
            affinity.merge(a.getCategory(), 1.0, Double::sum);
            prices.add(a.getCurrentPrice().doubleValue());
        }
        List<Auction> pool;
        if (affinity.isEmpty()) {
            pool = auctions.findAll(PageRequest.of(0, 60)).getContent().stream()
                    .filter(a -> a.getStatus() == AuctionStatus.ACTIVE && !a.getSellerId().equals(me.id())).toList();
        } else {
            pool = new ArrayList<>(auctions.activeInCategories(affinity.keySet(), me.id(), PageRequest.of(0, 60)));
            if (pool.size() < 12) {
                auctions.findAll(PageRequest.of(0, 40)).getContent().stream()
                        .filter(a -> a.getStatus() == AuctionStatus.ACTIVE && !a.getSellerId().equals(me.id()))
                        .filter(a -> pool.stream().noneMatch(p -> p.getId().equals(a.getId()))).forEach(pool::add);
            }
        }
        double typical = prices.isEmpty() ? 0 : prices.stream().mapToDouble(Double::doubleValue).sorted().skip(prices.size() / 2).findFirst().orElse(0);
        long now = System.currentTimeMillis();
        Map<UUID, Double> score = new HashMap<>();
        Map<UUID, String> reason = new HashMap<>();
        for (Auction a : pool) {
            if (seen.contains(a.getId())) continue;
            double s = affinity.getOrDefault(a.getCategory(), 0.0) * 3;
            if (typical > 0) s += 2 / (1 + Math.abs(Math.log(a.getCurrentPrice().doubleValue() / typical)));
            double hoursLeft = (a.getEndTime().toEpochMilli() - now) / 3_600_000.0;
            if (hoursLeft < 24) s += 1.5;
            s += Math.log1p(a.getBidCount() + a.getWatchCount()) * 0.6;
            score.put(a.getId(), s);
            reason.put(a.getId(), affinity.containsKey(a.getCategory()) ? "Because you follow " + a.getCategory().label()
                    : hoursLeft < 24 ? "Ending soon" : a.getBidCount() > 3 ? "Popular right now" : "Fresh listing");
        }
        List<Auction> ranked = pool.stream().filter(a -> score.containsKey(a.getId()))
                .sorted(Comparator.comparingDouble((Auction a) -> -score.get(a.getId()))).limit(12).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        List<Views.AuctionView> items = views.auctions(ranked, me);
        out.put("items", items);
        out.put("reasons", reason.entrySet().stream().filter(e -> ranked.stream().anyMatch(a -> a.getId().equals(e.getKey())))
                .collect(java.util.stream.Collectors.toMap(e -> e.getKey().toString(), Map.Entry::getValue)));
        out.put("source", "behavioural");
        return out;
    }

    // ------------------------------------------------------------------ helpers

    private BigDecimal medianSold(Category cat, String hint) {
        List<Auction> comps = anyOf(hint).isEmpty() ? List.of() : auctions.soldSimilar(anyOf(hint), UUID.randomUUID());
        if (comps.isEmpty()) comps = auctions.soldInCategory(cat, UUID.randomUUID(), PageRequest.of(0, 10));
        List<BigDecimal> p = comps.stream().map(Auction::getFinalPrice).filter(x -> x != null).sorted().toList();
        return p.isEmpty() ? null : p.get(p.size() / 2);
    }

    static ItemCondition parseCondition(String c) {
        try { return c == null ? ItemCondition.GOOD : ItemCondition.valueOf(c.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { return ItemCondition.GOOD; }
    }

    private static List<String> strings(JsonNode arr) {
        List<String> out = new ArrayList<>();
        arr.forEach(n -> out.add(n.asText()));
        return out;
    }

    private static List<String> tagsFrom(String h) {
        return java.util.Arrays.stream(h.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")).filter(w -> w.length() > 2).distinct().limit(6).toList();
    }

    private static String capitalize(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    static BigDecimal round(double v) {
        if (v <= 0) return null;
        double step = v < 1_000 ? 10 : v < 10_000 ? 100 : v < 100_000 ? 500 : 1_000;
        return BigDecimal.valueOf(Math.round(v / step) * step).setScale(0, RoundingMode.HALF_UP);
    }
}
