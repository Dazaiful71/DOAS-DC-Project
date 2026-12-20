package com.auction.system.service;

import com.auction.system.cluster.ClusterClock;
import com.auction.system.cluster.ElectionService;
import com.auction.system.cluster.EventBus;
import com.auction.system.cluster.TwoPhaseCommitService;
import com.auction.system.common.ApiException;
import com.auction.system.domain.Auction;
import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.Category;
import com.auction.system.domain.ItemCondition;
import com.auction.system.domain.User;
import com.auction.system.domain.Watch;
import com.auction.system.domain.WatchId;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.BidRepository;
import com.auction.system.repo.UserRepository;
import com.auction.system.repo.WatchRepository;
import com.auction.system.security.AuthUser;
import com.auction.system.web.dto.Requests;
import com.auction.system.web.dto.Views;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuctionService {
    private final jakarta.persistence.EntityManager em;
    private final AuctionRepository auctions;
    private final BidRepository bids;
    private final UserRepository users;
    private final WatchRepository watches;
    private final ViewMapper views;
    private final EventBus bus;
    private final NotificationService notifications;
    private final ModerationService moderation;
    private final ClusterClock clock;
    private final org.springframework.transaction.support.TransactionTemplate tx;
    @Lazy private final ElectionService election;
    @Lazy private final TwoPhaseCommitService twoPc;

    public record SearchParams(String q, String category, String status, BigDecimal minPrice, BigDecimal maxPrice,
                               Integer endingWithinHours, String condition, UUID sellerId, String sort,
                               int page, int size, List<UUID> restrictToIds) {}

    // ---------------------------------------------------------------- create / edit / cancel

    @Transactional
    public Views.AuctionView create(AuthUser me, Requests.CreateAuction r) {
        User seller = users.findById(me.id()).orElseThrow(() -> ApiException.notFound("User"));
        Auction a = new Auction();
        a.setSellerId(seller.getId());
        applyFields(a, r.title(), r.description(), r.category(), r.condition(), r.startingPrice(), r.reservePrice(),
                r.buyNowPrice(), r.imageUrls(), r.tags());
        a.setMinIncrement(r.minIncrement());
        a.setCurrentPrice(a.getStartingPrice());
        Instant now = clock.now();
        int hours = r.durationHours() == null ? 72 : r.durationHours();
        a.setStartTime(now);
        a.setEndTime(now.plus(Duration.ofHours(hours)));
        a.setOriginalEndTime(a.getEndTime());
        ModerationService.Verdict v = moderation.review(a.getTitle(), a.getDescription(), a.getCategory().label());
        a.setStatus(v.flagged() ? AuctionStatus.PENDING_REVIEW : AuctionStatus.ACTIVE);
        a.setModerationNote(v.flagged() ? v.reason() : null);
        auctions.save(a);
        if (a.isActive()) {
            bus.publish("auction.created", "/topic/feed", Map.of("type", "LISTED", "auctionId", a.getId(),
                    "title", a.getTitle(), "price", a.getCurrentPrice(), "imageUrl", firstImage(a)));
        } else {
            notifications.notify(a.getSellerId(), "MODERATION", "Your listing is under review",
                    "\"" + a.getTitle() + "\" was held for a quick check: " + v.reason(), "/auctions/" + a.getId());
        }
        return views.auction(a, me);
    }

    @Transactional
    public Views.AuctionView update(AuthUser me, UUID id, Requests.UpdateAuction r) {
        Auction a = auctions.lockById(id).orElseThrow(() -> ApiException.notFound("Auction"));
        if (!a.getSellerId().equals(me.id())) throw ApiException.forbidden("Only the seller can edit this listing");
        if (a.getStatus() != AuctionStatus.ACTIVE && a.getStatus() != AuctionStatus.PENDING_REVIEW) {
            throw ApiException.conflict("NOT_EDITABLE", "This listing can no longer be edited");
        }
        if (a.getBidCount() > 0) throw ApiException.conflict("HAS_BIDS", "Listings can't be edited once bidding has started");
        applyFields(a,
                r.title() != null ? r.title() : a.getTitle(),
                r.description() != null ? r.description() : a.getDescription(),
                r.category() != null ? r.category() : a.getCategory().name(),
                r.condition() != null ? r.condition() : a.getCondition().name(),
                r.startingPrice() != null ? r.startingPrice() : a.getStartingPrice(),
                r.reservePrice() != null ? r.reservePrice() : a.getReservePrice(),
                r.buyNowPrice() != null ? r.buyNowPrice() : a.getBuyNowPrice(),
                r.imageUrls() != null ? r.imageUrls() : a.getImageUrls(),
                r.tags() != null ? r.tags() : a.getTags());
        a.setCurrentPrice(a.getStartingPrice());
        ModerationService.Verdict v = moderation.review(a.getTitle(), a.getDescription(), a.getCategory().label());
        if (v.flagged()) {
            a.setStatus(AuctionStatus.PENDING_REVIEW);
            a.setModerationNote(v.reason());
        }
        auctions.save(a);
        publish(a);
        return views.auction(a, me);
    }

    private void applyFields(Auction a, String title, String description, String category, String condition,
                             BigDecimal starting, BigDecimal reserve, BigDecimal buyNow, List<String> images, List<String> tags) {
        a.setTitle(title.trim());
        a.setDescription(description.trim());
        a.setCategory(Category.parse(category));
        a.setCondition(parseCondition(condition));
        a.setStartingPrice(money(starting));
        a.setReservePrice(reserve == null ? null : money(reserve));
        a.setBuyNowPrice(buyNow == null ? null : money(buyNow));
        if (a.getReservePrice() != null && a.getReservePrice().compareTo(a.getStartingPrice()) < 0) {
            throw ApiException.badRequest("BAD_RESERVE", "Reserve price can't be below the starting price");
        }
        if (a.getBuyNowPrice() != null) {
            BigDecimal floor = a.getReservePrice() != null ? a.getReservePrice() : a.getStartingPrice();
            if (a.getBuyNowPrice().compareTo(floor) <= 0) {
                throw ApiException.badRequest("BAD_BUY_NOW", "Buy-now price must be above the starting and reserve prices");
            }
        }
        List<String> imgs = new ArrayList<>();
        if (images != null) for (String u : images) {
            String safe = FileStorageService.requireSafeImageUrl(u);
            if (safe != null) imgs.add(safe);
        }
        a.setImageUrls(imgs.stream().limit(8).toList());
        LinkedHashSet<String> cleanTags = new LinkedHashSet<>();
        if (tags != null) for (String t : tags) {
            String c = t == null ? "" : t.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 \\-]", "");
            if (!c.isBlank()) cleanTags.add(c.length() > 30 ? c.substring(0, 30) : c);
        }
        a.setTags(new ArrayList<>(cleanTags).subList(0, Math.min(12, cleanTags.size())));
    }

    static ItemCondition parseCondition(String c) {
        if (c == null || c.isBlank()) return ItemCondition.GOOD;
        try {
            return ItemCondition.valueOf(c.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_'));
        } catch (IllegalArgumentException e) {
            return ItemCondition.GOOD;
        }
    }

    static BigDecimal money(BigDecimal v) { return v.setScale(2, java.math.RoundingMode.HALF_UP); }

    @Transactional
    public Views.AuctionView cancel(AuthUser me, UUID id) {
        Auction a = auctions.lockById(id).orElseThrow(() -> ApiException.notFound("Auction"));
        boolean seller = a.getSellerId().equals(me.id());
        if (!seller && !me.isAdmin()) throw ApiException.forbidden("Only the seller can cancel this listing");
        if (a.getStatus() != AuctionStatus.ACTIVE && a.getStatus() != AuctionStatus.PENDING_REVIEW) {
            throw ApiException.conflict("NOT_CANCELLABLE", "This listing has already finished");
        }
        if (seller && !me.isAdmin() && a.getBidCount() > 0) {
            throw ApiException.conflict("HAS_BIDS", "Listings with bids can't be cancelled. Contact support if something is wrong.");
        }
        UUID leader = a.getLeaderId();
        a.setStatus(AuctionStatus.CANCELLED);
        a.setLeaderMax(null);
        auctions.save(a);
        if (leader != null) {
            notifications.notify(leader, "CANCELLED", "An auction you were winning was cancelled",
                    "\"" + a.getTitle() + "\" was cancelled. Your held funds are released.", "/auctions/" + a.getId());
        }
        publish(a);
        return views.auction(a, me);
    }

    // ---------------------------------------------------------------- reads

    public Auction require(UUID id) { return auctions.findById(id).orElseThrow(() -> ApiException.notFound("Auction")); }

    /** Like get, but does not count as a page view (used by the replay screen). */
    @Transactional(readOnly = true)
    public Views.AuctionView peek(UUID id, AuthUser viewer) {
        Auction a = require(id);
        boolean privileged = viewer != null && (viewer.isAdmin() || viewer.id().equals(a.getSellerId()));
        if ((a.getStatus() == AuctionStatus.PENDING_REVIEW || a.getStatus() == AuctionStatus.REJECTED) && !privileged) {
            throw ApiException.notFound("Auction");
        }
        return views.auction(a, viewer);
    }

    @Transactional
    public Views.AuctionView get(UUID id, AuthUser viewer) {
        Auction a = require(id);
        boolean privileged = viewer != null && (viewer.isAdmin() || viewer.id().equals(a.getSellerId()));
        if ((a.getStatus() == AuctionStatus.PENDING_REVIEW || a.getStatus() == AuctionStatus.REJECTED) && !privileged) {
            throw ApiException.notFound("Auction");
        }
        auctions.incrementViews(id);
        // Count the view with a single UPDATE and never write the row back: the entity is detached
        // before it is touched, so a page view can't race a concurrent bid (it used to fail the
        // optimistic version check, or without one would overwrite the new price).
        em.detach(a);
        a.setViewCount(a.getViewCount() + 1);
        return views.auction(a, viewer);
    }

    public Views.PageView<Views.AuctionView> search(SearchParams p, AuthUser viewer) {
        int size = Math.max(1, Math.min(p.size(), 48));
        List<UUID> ftIds = null;
        if (p.q() != null && !p.q().isBlank()) {
            ftIds = auctions.fullTextIds(p.q().trim());
        }
        final List<UUID> textIds = ftIds;
        final String like = p.q() == null ? null : "%" + p.q().trim().toLowerCase(Locale.ROOT) + "%";
        Instant now = clock.now();
        Specification<Auction> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            String status = p.status() == null ? "ACTIVE" : p.status().toUpperCase(Locale.ROOT);
            switch (status) {
                case "ALL" -> ps.add(root.get("status").in(AuctionStatus.ACTIVE, AuctionStatus.SOLD, AuctionStatus.UNSOLD));
                case "ENDED" -> ps.add(root.get("status").in(AuctionStatus.SOLD, AuctionStatus.UNSOLD));
                case "SOLD" -> ps.add(cb.equal(root.get("status"), AuctionStatus.SOLD));
                default -> ps.add(cb.equal(root.get("status"), AuctionStatus.ACTIVE));
            }
            if (p.category() != null && !p.category().isBlank() && !p.category().equalsIgnoreCase("ALL")) {
                ps.add(cb.equal(root.get("category"), Category.parse(p.category())));
            }
            if (p.condition() != null && !p.condition().isBlank()) ps.add(cb.equal(root.get("condition"), parseCondition(p.condition())));
            if (p.minPrice() != null) ps.add(cb.greaterThanOrEqualTo(root.get("currentPrice"), p.minPrice()));
            if (p.maxPrice() != null) ps.add(cb.lessThanOrEqualTo(root.get("currentPrice"), p.maxPrice()));
            if (p.endingWithinHours() != null) ps.add(cb.lessThanOrEqualTo(root.get("endTime"), now.plus(Duration.ofHours(p.endingWithinHours()))));
            if (p.sellerId() != null) ps.add(cb.equal(root.get("sellerId"), p.sellerId()));
            if (p.restrictToIds() != null) ps.add(p.restrictToIds().isEmpty() ? cb.disjunction() : root.get("id").in(p.restrictToIds()));
            if (like != null) {
                Predicate text = cb.or(cb.like(cb.lower(root.get("title")), like), cb.like(cb.lower(root.get("description")), like));
                ps.add(textIds != null && !textIds.isEmpty() ? cb.or(root.get("id").in(textIds), text) : text);
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
        Sort sort = switch (p.sort() == null ? "ending" : p.sort()) {
            case "newest" -> Sort.by(Sort.Direction.DESC, "createdAt");
            case "price_asc" -> Sort.by(Sort.Direction.ASC, "currentPrice");
            case "price_desc" -> Sort.by(Sort.Direction.DESC, "currentPrice");
            case "popular" -> Sort.by(Sort.Order.desc("bidCount"), Sort.Order.desc("watchCount"), Sort.Order.desc("viewCount"));
            default -> Sort.by(Sort.Direction.ASC, "endTime");
        };
        Page<Auction> page = auctions.findAll(spec, PageRequest.of(Math.max(0, p.page()), size, sort));
        return new Views.PageView<>(views.auctions(page.getContent(), viewer), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    public List<Views.CategoryView> categories() {
        Map<Category, Long> counts = new java.util.EnumMap<>(Category.class);
        for (Object[] row : auctions.activeCountByCategory()) counts.put((Category) row[0], (Long) row[1]);
        List<Views.CategoryView> out = new ArrayList<>();
        for (Category c : Category.values()) out.add(new Views.CategoryView(c.name(), c.label(), counts.getOrDefault(c, 0L)));
        return out;
    }

    public List<Views.AuctionView> myBids(AuthUser me) {
        List<Auction> list = auctions.findAllById(bids.auctionIdsBidOnBy(me.id()));
        list.sort(Comparator.comparing((Auction a) -> a.getStatus() != AuctionStatus.ACTIVE).thenComparing(Auction::getEndTime));
        return views.auctions(list, me);
    }

    public List<Views.AuctionView> selling(AuthUser me) {
        return views.auctions(auctions.findBySellerIdOrderByCreatedAtDesc(me.id(), PageRequest.of(0, 100)).getContent(), me);
    }

    public List<Views.AuctionView> won(AuthUser me) {
        return views.auctions(auctions.findByWinnerIdOrderByEndTimeDesc(me.id()), me);
    }

    // ---------------------------------------------------------------- watchlist

    @Transactional
    public Views.AuctionView toggleWatch(AuthUser me, UUID id, boolean watch) {
        Auction a = auctions.lockById(id).orElseThrow(() -> ApiException.notFound("Auction"));
        boolean exists = watches.existsByUserIdAndAuctionId(me.id(), id);
        if (watch && !exists) {
            watches.save(new Watch(me.id(), id));
            a.setWatchCount(a.getWatchCount() + 1);
        } else if (!watch && exists) {
            watches.deleteById(new WatchId(me.id(), id));
            a.setWatchCount(Math.max(0, a.getWatchCount() - 1));
        }
        auctions.save(a);
        return views.auction(a, me);
    }

    public List<Views.AuctionView> watchlist(AuthUser me) {
        List<UUID> ids = watches.findByUserIdOrderByCreatedAtDesc(me.id()).stream().map(Watch::getAuctionId).toList();
        List<Auction> list = new ArrayList<>(auctions.findAllById(ids));
        list.sort(Comparator.comparing((Auction a) -> a.getStatus() != AuctionStatus.ACTIVE).thenComparing(Auction::getEndTime));
        return views.auctions(list, me);
    }

    // ---------------------------------------------------------------- admin

    public Views.PageView<Views.AuctionView> moderationQueue(AuthUser admin) {
        Page<Auction> p = auctions.findByStatusOrderByCreatedAtAsc(AuctionStatus.PENDING_REVIEW, PageRequest.of(0, 50));
        return new Views.PageView<>(views.auctions(p.getContent(), admin), 0, 50, p.getTotalElements(), p.getTotalPages());
    }

    @Transactional
    public Views.AuctionView moderate(AuthUser admin, UUID id, String decision, String note) {
        Auction a = auctions.lockById(id).orElseThrow(() -> ApiException.notFound("Auction"));
        if (a.getStatus() != AuctionStatus.PENDING_REVIEW) throw ApiException.conflict("NOT_PENDING", "Listing is not awaiting review");
        if ("APPROVE".equals(decision)) {
            Duration d = Duration.between(a.getStartTime(), a.getOriginalEndTime());
            Instant now = clock.now();
            a.setStartTime(now);
            a.setEndTime(now.plus(d));
            a.setOriginalEndTime(a.getEndTime());
            a.setStatus(AuctionStatus.ACTIVE);
            a.setModerationNote(note);
            notifications.notify(a.getSellerId(), "MODERATION", "Your listing is live",
                    "\"" + a.getTitle() + "\" passed review and is now accepting bids.", "/auctions/" + a.getId());
        } else {
            a.setStatus(AuctionStatus.REJECTED);
            a.setModerationNote(note == null || note.isBlank() ? a.getModerationNote() : note);
            notifications.notify(a.getSellerId(), "MODERATION", "Your listing was not approved",
                    "\"" + a.getTitle() + "\": " + a.getModerationNote(), "/auctions/" + a.getId());
        }
        auctions.save(a);
        publish(a);
        return views.auction(a, admin);
    }

    /** Ends an auction now. The coordinator closes it with 2PC; other nodes just move the deadline. */
    public Views.AuctionView endNow(AuthUser admin, UUID id) {
        tx.executeWithoutResult(st -> {
            Auction a = auctions.lockById(id).orElseThrow(() -> ApiException.notFound("Auction"));
            if (!a.isActive()) throw ApiException.conflict("NOT_ACTIVE", "Auction is not active");
            a.setEndTime(clock.now());
            auctions.save(a);
        });
        if (election.isLeaderWithLease()) twoPc.closeAuction(id, "ended by admin " + admin.username());
        return views.auction(require(id), admin);
    }

    // ---------------------------------------------------------------- events

    public void publish(Auction a) {
        bus.publish("auction", "/topic/auctions/" + a.getId(), views.auction(a, null));
    }

    static String firstImage(Auction a) {
        return a.getImageUrls() == null || a.getImageUrls().isEmpty() ? "" : a.getImageUrls().get(0);
    }
}
