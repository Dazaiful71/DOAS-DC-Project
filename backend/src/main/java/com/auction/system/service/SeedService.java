package com.auction.system.service;

import com.auction.system.cluster.DistributedLock;
import com.auction.system.config.AppProperties;
import com.auction.system.domain.*;
import com.auction.system.repo.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Demo data so a fresh deployment looks alive: members, live auctions across categories (some ending
 * within minutes to show anti-sniping), sold history for AI price comparables, completed orders with
 * ratings, and a planted shill-bidding pattern for the fraud console. Runs once, on one node, guarded
 * by a Redis lock and an empty-database check. Product photos are hotlinked from Unsplash.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeedService {
    private static final String DEMO_PASSWORD = "Demo@12345";
    private static final String ADMIN_PASSWORD = "Admin@12345";

    private final AppProperties props;
    private final DistributedLock lock;
    private final TransactionTemplate tx;
    private final UserService userService;
    private final WalletService wallet;
    private final UserRepository users;
    private final AuctionRepository auctions;
    private final BidRepository bids;
    private final OrderRepository orders;
    private final RatingRepository ratings;
    private final WatchRepository watches;

    private final Random rnd = new Random(42);
    private long lamport = 1;

    private record Item(String title, Category cat, ItemCondition cond, String img, long start, String desc, String... tags) {}

    static String img(String id) { return "https://images.unsplash.com/photo-" + id + "?auto=format&fit=crop&w=1200&q=80"; }

    @EventListener(ApplicationReadyEvent.class)
    @Order(50)
    public void seed() {
        if (!props.auction().seedDemoData()) return;
        var lease = lock.tryAcquire("seed", 120_000, 60_000);
        if (lease.isEmpty()) return;
        try {
            if (users.count() > 0) return;
            log.info("Seeding demo data...");
            tx.executeWithoutResult(s -> run());
            log.info("Demo data ready: {} users, {} auctions, {} bids", users.count(), auctions.count(), bids.count());
        } catch (Exception e) {
            log.error("Seeding failed", e);
        } finally {
            lock.release(lease.get());
        }
    }

    private void run() {
        User admin = user("admin", "admin@doas.app", ADMIN_PASSWORD, "Platform Admin", Role.ADMIN, "seed", null);
        User aarav = user("aarav", "aarav@doas.app", DEMO_PASSWORD, "Aarav Mehta", Role.USER, "seed", "Mumbai");
        User priya = user("priya", "priya@doas.app", DEMO_PASSWORD, "Priya Sharma", Role.USER, "seed", "Bengaluru");
        User rohan = user("rohan", "rohan@doas.app", DEMO_PASSWORD, "Rohan Iyer", Role.USER, "seed", "Chennai");
        User meera = user("meera", "meera@doas.app", DEMO_PASSWORD, "Meera Kapoor", Role.USER, "seed", "Delhi");
        User kabir = user("kabir", "kabir@doas.app", DEMO_PASSWORD, "Kabir Singh", Role.USER, "seed", "Pune");
        User zoya = user("zoya", "zoya@doas.app", DEMO_PASSWORD, "Zoya Khan", Role.USER, "seed", "Hyderabad");
        User flash = user("flashdeals_in", "flash@doas.app", DEMO_PASSWORD, "Flash Deals India", Role.USER, "203.0.113.7", "Noida");
        User buddy = user("bidbuddy99", "buddy@doas.app", DEMO_PASSWORD, "Bid Buddy", Role.USER, "203.0.113.7", "Noida");
        priya.setBio("Camera nerd and sneaker collector. Everything ships in 48h, double boxed.");
        rohan.setBio("Watches, vintage audio and the occasional guitar.");
        meera.setBio("Original artwork and handmade jewellery.");
        users.saveAll(List.of(priya, rohan, meera));

        List<User> sellers = List.of(priya, rohan, meera, kabir, zoya);
        List<User> bidders = List.of(aarav, priya, rohan, meera, kabir, zoya);
        Instant now = Instant.now();

        // --------------------------------------------------------------- live auctions
        List<Item> live = List.of(
                new Item("Rolex Explorer 36mm, ref. 124270 (2021, box & papers)", Category.WATCHES, ItemCondition.LIKE_NEW, "1587836374828-4dbafa94cf0e", 450_000,
                        "Oystersteel case, black dial with luminous 3-6-9 numerals. Serviced 2024, keeps +2s/day. Full box, papers and warranty card.", "rolex", "explorer", "automatic", "swiss"),
                new Item("Seiko 5 Sports SRPD55 Automatic", Category.WATCHES, ItemCondition.GOOD, "1524592094714-0f0654e20314", 9_000,
                        "4R36 automatic with day-date. Light desk-diving marks on the clasp, crystal is clean. Runs strong.", "seiko", "automatic", "field watch"),
                new Item("Vintage HMT Janata Hand-wound (1978)", Category.WATCHES, ItemCondition.FAIR, "1524592094714-0f0654e20314", 2_500,
                        "Classic HMT Janata, original dial with honest patina. Winds and keeps decent time. A piece of Indian watch history.", "hmt", "vintage", "hand-wound"),
                new Item("Air Jordan 1 Retro High OG 'Chicago', UK 9", Category.SNEAKERS, ItemCondition.LIKE_NEW, "1542291026-7eec264c27ff", 18_000,
                        "Worn twice indoors, no creasing. Original box, extra laces, receipt available.", "jordan", "nike", "retro", "grail"),
                new Item("Nike Dunk Low 'Panda', UK 8, deadstock", Category.SNEAKERS, ItemCondition.NEW, "1600185365483-26d7a4cc7519", 7_000,
                        "Brand new, never tried on. SNKRS purchase with tag still attached.", "nike", "dunk", "deadstock"),
                new Item("Adidas Yeezy Boost 350 V2, UK 10", Category.SNEAKERS, ItemCondition.LIKE_NEW, "1595950653106-6c9ebd614d3a", 15_000,
                        "Lightly worn, soles cleaned, Primeknit has no snags. Ending soon, so late bids extend the clock.", "yeezy", "adidas", "boost"),
                new Item("Sony WH-1000XM5 Noise Cancelling Headphones", Category.ELECTRONICS, ItemCondition.LIKE_NEW, "1505740420928-5e560c06d30e", 14_000,
                        "Black, 6 months old, under Sony India warranty till next year. Comes with case and cable.", "sony", "anc", "headphones"),
                new Item("iPhone 15 Pro 256GB, Natural Titanium", Category.ELECTRONICS, ItemCondition.LIKE_NEW, "1510557880182-3d4d3cba35a5", 70_000,
                        "Battery health 97%, always used in a case with a screen guard. Box and unused cable included.", "apple", "iphone", "smartphone"),
                new Item("MacBook Pro 14\" M3 Pro, 18GB / 512GB", Category.ELECTRONICS, ItemCondition.LIKE_NEW, "1517336714731-489689fd1ca8", 120_000,
                        "Space Black, 41 battery cycles, AppleCare+ until 2026. No scratches or dents.", "apple", "macbook", "laptop"),
                new Item("Apple Watch Series 8, 45mm GPS, Midnight", Category.ELECTRONICS, ItemCondition.GOOD, "1546868871-7041f2a55e12", 18_000,
                        "Battery health 91%, always worn with a screen guard. Two straps and the magnetic charger included.", "apple", "watch", "smartwatch"),
                new Item("Polaroid OneStep+ Instant Camera", Category.CAMERAS, ItemCondition.GOOD, "1526170375885-4d8ecf77b99f", 6_000,
                        "Bluetooth app control, works perfectly. Comes with one unopened i-Type film pack.", "polaroid", "instant", "film"),
                new Item("Sony FE 24-70mm f/2.8 GM II Lens", Category.CAMERAS, ItemCondition.LIKE_NEW, "1516035069371-29a1b244cc32", 110_000,
                        "Crystal-clear glass, no haze or fungus. Hood, caps and pouch included. Bought from Sony Center.", "sony", "lens", "g master"),
                new Item("Canon EOS 5D Mark IV Body (32k shutter)", Category.CAMERAS, ItemCondition.GOOD, "1502920917128-1aa500764cbd", 95_000,
                        "Full-frame workhorse, sensor recently cleaned. Two batteries and charger included.", "canon", "dslr", "full frame"),
                new Item("Fender Player Stratocaster, Tidepool", Category.MUSIC, ItemCondition.GOOD, "1510915361894-db8b60106cb1", 45_000,
                        "Mexican Strat, set up with 10s, low action and no fret buzz. Gig bag included.", "fender", "guitar", "stratocaster"),
                new Item("Original Abstract Acrylic on Canvas, 36 x 48 in", Category.ART, ItemCondition.NEW, "1579783902614-a3fb3927b6a5", 30_000,
                        "One-of-one original, signed on the back, ready to hang. Certificate of authenticity included.", "original art", "abstract", "acrylic"),
                new Item("Limited Edition Giclee Print, signed (12/50)", Category.ART, ItemCondition.NEW, "1541961017774-22349e4a1262", 8_000,
                        "Archival pigment print on 310gsm cotton rag, hand-signed and numbered.", "print", "limited edition"),
                new Item("18K Gold Solitaire Ring, 0.5ct (IGI certified)", Category.JEWELRY, ItemCondition.NEW, "1515562141207-7a88fb7ce338", 65_000,
                        "Round brilliant, G colour, VS1 clarity. IGI certificate and hallmark included. Size 14, resizable.", "diamond", "gold", "ring"),
                new Item("Handcrafted Kundan Choker Necklace Set", Category.JEWELRY, ItemCondition.NEW, "1599643478518-a784e5dc4c8f", 22_000,
                        "Bridal kundan choker with matching earrings, made by Jaipur artisans.", "kundan", "bridal", "necklace"),
                new Item("Royal Enfield Classic 350 (2021, 8,200 km)", Category.VEHICLES, ItemCondition.GOOD, "1558981806-ec527fa84c39", 120_000,
                        "Single owner, all services at the authorised centre, insurance valid. Delhi registration.", "royal enfield", "motorcycle", "classic 350"),
                new Item("Harry Potter Complete Box Set, Bloomsbury Hardcover", Category.BOOKS, ItemCondition.LIKE_NEW, "1512820790803-83ca734da794", 3_500,
                        "All seven books in the slipcase. Read once, spines uncracked.", "harry potter", "books", "box set"),
                new Item("Mid-century Velvet 3-Seater Sofa, Emerald", Category.HOME, ItemCondition.GOOD, "1555041469-a586c61ea9bc", 25_000,
                        "Solid teak legs, deep seats. Pickup in Bengaluru or shipping at cost.", "sofa", "mid-century", "velvet"),
                new Item("PS5 DualSense Controller, Cosmic Red", Category.GAMING, ItemCondition.LIKE_NEW, "1486401899868-0e435ed85128", 3_000,
                        "No stick drift, adaptive triggers perfect. Original box.", "ps5", "playstation", "controller"),
                new Item("Genuine Leather Biker Jacket, size M", Category.FASHION, ItemCondition.GOOD, "1551028719-00167b16eac5", 6_000,
                        "Heavy cowhide, broken in nicely, all zips work. Fits like a 38-40 chest.", "leather", "jacket", "biker"),
                new Item("Ray-Ban Wayfarer Classic RB2140", Category.FASHION, ItemCondition.LIKE_NEW, "1572635196237-14b3f281503f", 4_000,
                        "G-15 lenses, no scratches. Case and cloth included.", "ray-ban", "sunglasses"),
                new Item("Carbon Road Bike, Shimano 105, 54cm", Category.SPORTS, ItemCondition.GOOD, "1485965120184-e220f721d03e", 60_000,
                        "Full carbon frame, 22-speed 105 groupset, tubeless-ready wheels. About 3,000 km ridden.", "road bike", "cycling", "shimano"),
                new Item("Designer Leather Tote Bag, Tan", Category.FASHION, ItemCondition.LIKE_NEW, "1548036328-c9fa89d128fa", 15_000,
                        "Full-grain leather, used a handful of times. Dust bag included.", "tote", "leather", "bag"));

        long[] minutesLeft = {4320, 360, 45, 1200, 2880, 9, 1440, 2880, 5760, 1500, 300, 4320, 2600, 1440, 7200, 2880, 4320, 1440, 8640, 30, 5760, 180, 1440, 720, 4320, 2880};
        List<Auction> liveAuctions = new ArrayList<>();
        for (int i = 0; i < live.size(); i++) {
            Item it = live.get(i);
            User seller = sellers.get(i % sellers.size());
            Instant end = now.plus(Duration.ofMinutes(minutesLeft[i]));
            Instant start = end.minus(Duration.ofDays(7)).isBefore(now.minus(Duration.ofDays(3))) ? now.minus(Duration.ofDays(3)) : end.minus(Duration.ofDays(7));
            Auction a = auction(it, seller, start, end);
            if (i == 0) a.setReservePrice(BigDecimal.valueOf(560_000));
            if (i == 7) a.setBuyNowPrice(BigDecimal.valueOf(98_000));
            if (i == 21) a.setBuyNowPrice(BigDecimal.valueOf(5_200));
            if (i == 4) a.setBuyNowPrice(BigDecimal.valueOf(12_500));
            if (i == 16) a.setReservePrice(BigDecimal.valueOf(80_000));
            auctions.save(a);
            int nBids = i % 4 == 3 ? 0 : 2 + rnd.nextInt(9);
            simulateBidding(a, bidders, nBids, start, now);
            a.setWatchCount(rnd.nextInt(40));
            a.setViewCount(a.getWatchCount() * 6 + rnd.nextInt(300));
            auctions.save(a);
            liveAuctions.add(a);
        }
        Auction flashLive = auction(new Item("PlayStation 5 Disc Edition + 2 DualSense", Category.GAMING, ItemCondition.LIKE_NEW, "1606144042614-b2417e99c4e3", 32_000,
                "Bought last Diwali, barely used. Box, bill and a second controller included.", "ps5", "playstation", "console"), flash, now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(2)));
        auctions.save(flashLive);
        simulateBidding(flashLive, List.of(buddy, aarav), 4, flashLive.getStartTime(), now);
        auctions.save(flashLive);

        // --------------------------------------------------------------- sold history (price comparables)
        List<Item> history = List.of(
                new Item("Seiko 5 Sports SRPD51 Automatic", Category.WATCHES, ItemCondition.GOOD, "1524592094714-0f0654e20314", 6_000, "Blue dial, bracelet sized for 7in wrist.", "seiko", "automatic"),
                new Item("Fossil Gen 6 Smartwatch, 44mm", Category.WATCHES, ItemCondition.GOOD, "1523275335684-37898b6baf30", 9_000, "Wear OS, battery lasts a day, both straps.", "fossil", "smartwatch"),
                new Item("Air Jordan 1 High 'Bred Toe', UK 9", Category.SNEAKERS, ItemCondition.GOOD, "1491553895911-0055eca6402d", 14_000, "Light creasing, box included.", "jordan", "nike"),
                new Item("Nike Dunk Low 'Panda', UK 9", Category.SNEAKERS, ItemCondition.LIKE_NEW, "1600185365483-26d7a4cc7519", 6_500, "Worn once.", "nike", "dunk"),
                new Item("Yeezy Boost 350 V2 'Zebra', UK 9", Category.SNEAKERS, ItemCondition.GOOD, "1560343090-f0409e92791a", 12_000, "Cleaned, minor sole yellowing.", "yeezy", "adidas"),
                new Item("Sony WH-1000XM4 Headphones", Category.ELECTRONICS, ItemCondition.GOOD, "1505740420928-5e560c06d30e", 11_000, "Black, ear pads replaced.", "sony", "headphones"),
                new Item("iPhone 14 Pro 128GB, Deep Purple", Category.ELECTRONICS, ItemCondition.GOOD, "1510557880182-3d4d3cba35a5", 55_000, "Battery 89%.", "apple", "iphone"),
                new Item("MacBook Air M2 13\", 8GB/256GB", Category.ELECTRONICS, ItemCondition.LIKE_NEW, "1525547719571-a2d4ac8945e2", 65_000, "Midnight, 60 cycles.", "apple", "macbook"),
                new Item("Apple Watch Series 7, 41mm", Category.ELECTRONICS, ItemCondition.GOOD, "1546868871-7041f2a55e12", 14_000, "Battery 88%, sport band.", "apple", "watch", "smartwatch"),
                new Item("Polaroid Now Instant Camera", Category.CAMERAS, ItemCondition.GOOD, "1526170375885-4d8ecf77b99f", 5_000, "White, works great.", "polaroid", "instant"),
                new Item("Sony A7 III Body", Category.CAMERAS, ItemCondition.GOOD, "1502920917128-1aa500764cbd", 85_000, "45k shutter.", "sony", "mirrorless"),
                new Item("Canon EOS R6 Body", Category.CAMERAS, ItemCondition.LIKE_NEW, "1510127034890-ba27508e9f1c", 120_000, "8k shutter, warranty.", "canon", "mirrorless"),
                new Item("Fender Player Telecaster, Butterscotch", Category.MUSIC, ItemCondition.GOOD, "1510915361894-db8b60106cb1", 42_000, "Fresh setup.", "fender", "guitar"),
                new Item("Royal Enfield Meteor 350 (2022)", Category.VEHICLES, ItemCondition.GOOD, "1568772585407-9361f9bf3a87", 140_000, "6,000 km, single owner.", "royal enfield", "motorcycle"),
                new Item("Gold Plated Jhumka Earrings", Category.JEWELRY, ItemCondition.NEW, "1599643478518-a784e5dc4c8f", 4_000, "Temple design.", "jhumka", "gold"),
                new Item("Abstract Oil Painting, 24 x 36 in", Category.ART, ItemCondition.NEW, "1541961017774-22349e4a1262", 15_000, "Original, signed.", "original art", "oil"));
        int k = 0;
        Map<User, List<Integer>> ratingsFor = new HashMap<>();
        for (Item it : history) {
            User seller = sellers.get(k % sellers.size());
            Instant end = now.minus(Duration.ofDays(2 + k * 2L)).minus(Duration.ofHours(rnd.nextInt(20)));
            Auction a = auction(it, seller, end.minus(Duration.ofDays(5)), end);
            auctions.save(a);
            simulateBidding(a, bidders, 4 + rnd.nextInt(8), a.getStartTime(), end);
            closeAsSold(a, k == 3 ? OrderStatus.SHIPPED : OrderStatus.COMPLETED, ratingsFor);
            k++;
        }

        // --------------------------------------------------------------- planted shill pattern
        String[] shillTitles = {"Smartwatch AMOLED, 1.9in", "Fitness Smartwatch with SpO2", "PS4 Slim 500GB Console", "Work-from-home Desk Setup Bundle", "PS5 Digital Edition Console"};
        String[] shillImgs = {"1546868871-7041f2a55e12", "1546868871-7041f2a55e12", "1486401899868-0e435ed85128", "1593642632559-0c6d3fc62b89", "1606144042614-b2417e99c4e3"};
        for (int i = 0; i < shillTitles.length; i++) {
            Instant end = now.minus(Duration.ofDays(1 + i));
            Auction a = auction(new Item(shillTitles[i], Category.ELECTRONICS, ItemCondition.NEW, shillImgs[i], 1_500,
                    "Brand new in box, fast dispatch.", "deal", "electronics"), flash, end.minus(Duration.ofDays(3)), end);
            auctions.save(a);
            // buddy pushes the price up, a genuine buyer wins
            User genuine = bidders.get(i % bidders.size());
            simulateBidding(a, List.of(buddy, genuine, buddy, genuine), 6, a.getStartTime(), end);
            if (buddy.getId().equals(a.getLeaderId())) {
                placeSeedBid(a, genuine, a.getCurrentPrice().add(BigDecimal.valueOf(100)), BidKind.MANUAL, end.minusSeconds(60));
            }
            closeAsSold(a, OrderStatus.COMPLETED, ratingsFor);
        }

        // ratings -> user aggregates
        ratingsFor.forEach((u, stars) -> {
            u.setRatingCount(stars.size());
            u.setRatingAvg(BigDecimal.valueOf(stars.stream().mapToInt(Integer::intValue).average().orElse(0)).setScale(2, java.math.RoundingMode.HALF_UP));
            users.save(u);
        });

        // watchlists
        for (User u : List.of(aarav, kabir, zoya)) {
            for (int i = 0; i < 4; i++) {
                Auction a = liveAuctions.get(rnd.nextInt(liveAuctions.size()));
                if (!a.getSellerId().equals(u.getId()) && !watches.existsByUserIdAndAuctionId(u.getId(), a.getId())) watches.save(new Watch(u.getId(), a.getId()));
            }
        }
        users.save(admin);
    }

    private User user(String username, String email, String pw, String name, Role role, String ip, String location) {
        User u = userService.createUser(username, email, pw, name, role, ip);
        u.setLocation(location);
        wallet.apply(u, WalletTxType.DEPOSIT, BigDecimal.valueOf(1_000_000), "Demo funds");
        return users.save(u);
    }

    private Auction auction(Item it, User seller, Instant start, Instant end) {
        Auction a = new Auction();
        a.setSellerId(seller.getId());
        a.setTitle(it.title());
        a.setDescription(it.desc());
        a.setCategory(it.cat());
        a.setCondition(it.cond());
        a.setImageUrls(new ArrayList<>(List.of(img(it.img()))));
        a.setTags(new ArrayList<>(List.of(it.tags())));
        a.setStartingPrice(BigDecimal.valueOf(it.start()).setScale(2));
        a.setCurrentPrice(a.getStartingPrice());
        a.setStartTime(start);
        a.setEndTime(end);
        a.setOriginalEndTime(end);
        a.setStatus(AuctionStatus.ACTIVE);
        return a;
    }

    /** Plays out proxy bidding with the real engine so prices, leaders and hidden maxima are consistent. */
    private void simulateBidding(Auction a, List<User> pool, int n, Instant from, Instant to) {
        List<User> eligible = pool.stream().filter(u -> !u.getId().equals(a.getSellerId())).toList();
        if (eligible.isEmpty() || n == 0) return;
        long span = Math.max(60_000, Duration.between(from, to).toMillis() - 120_000);
        for (int i = 0; i < n; i++) {
            User u = eligible.get(rnd.nextInt(eligible.size()));
            if (u.getId().equals(a.getLeaderId())) continue;
            BidEngine.State st = new BidEngine.State(a.getStartingPrice(), a.getCurrentPrice(), a.getBidCount(), a.getLeaderId(),
                    a.getLeaderMax(), a.getMinIncrement());
            BigDecimal min = BidEngine.minNextBid(st);
            BigDecimal max = rnd.nextInt(3) == 0 ? min.multiply(BigDecimal.valueOf(1.05 + rnd.nextDouble() * 0.15)).setScale(0, java.math.RoundingMode.HALF_UP) : null;
            Instant at = from.plusMillis((long) (span * ((i + 1) / (double) (n + 1))));
            BidEngine.Outcome out = BidEngine.apply(st, u.getId(), min, max, max == null ? BidKind.MANUAL : BidKind.AUTO);
            for (BidEngine.PlacedBid pb : out.bids()) {
                Bid b = new Bid();
                b.setAuctionId(a.getId());
                b.setBidderId(pb.bidderId());
                b.setAmount(pb.amount());
                b.setKind(pb.kind());
                b.setLamport(lamport++);
                b.setNodeId(1 + rnd.nextInt(3));
                b.setFenceToken(0);
                b.setCreatedAt(at);
                at = at.plusMillis(1);
                bids.save(b);
            }
            a.setCurrentPrice(out.newPrice());
            a.setLeaderId(out.newLeaderId());
            a.setLeaderMax(out.newLeaderMax());
            a.setBidCount(a.getBidCount() + out.bids().size());
        }
    }

    private void placeSeedBid(Auction a, User u, BigDecimal amount, BidKind kind, Instant at) {
        Bid b = new Bid();
        b.setAuctionId(a.getId());
        b.setBidderId(u.getId());
        b.setAmount(amount);
        b.setKind(kind);
        b.setLamport(lamport++);
        b.setNodeId(1);
        b.setFenceToken(0);
        b.setCreatedAt(at);
        bids.save(b);
        a.setCurrentPrice(amount);
        a.setLeaderId(u.getId());
        a.setLeaderMax(amount);
        a.setBidCount(a.getBidCount() + 1);
    }

    private void closeAsSold(Auction a, OrderStatus status, Map<User, List<Integer>> ratingsFor) {
        if (a.getLeaderId() == null) {
            a.setStatus(AuctionStatus.UNSOLD);
            auctions.save(a);
            return;
        }
        a.setStatus(AuctionStatus.SOLD);
        a.setWinnerId(a.getLeaderId());
        a.setFinalPrice(a.getCurrentPrice());
        a.setLeaderMax(null);
        auctions.save(a);
        PurchaseOrder o = new PurchaseOrder();
        o.setAuctionId(a.getId());
        o.setBuyerId(a.getWinnerId());
        o.setSellerId(a.getSellerId());
        o.setAmount(a.getFinalPrice());
        o.setFee(a.getFinalPrice().multiply(props.auction().platformFeePercent()).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP));
        o.setStatus(status);
        o.setShippedAt(a.getEndTime().plus(Duration.ofDays(1)));
        if (status == OrderStatus.SHIPPED) o.setTracking("DTDC D12345678");
        if (status == OrderStatus.COMPLETED) o.setCompletedAt(a.getEndTime().plus(Duration.ofDays(4)));
        orders.save(o);
        if (status == OrderStatus.COMPLETED) {
            int stars = rnd.nextInt(10) < 8 ? 5 : 4;
            Rating r = new Rating();
            r.setOrderId(o.getId());
            r.setRaterId(o.getBuyerId());
            r.setRateeId(o.getSellerId());
            r.setStars(stars);
            r.setComment(stars == 5 ? pick("Exactly as described, super fast shipping!", "Great seller, item was packed really well.",
                    "Smooth transaction, would buy again.", "Item in even better condition than the photos.") : "Good item, shipping took a little long.");
            ratings.save(r);
            users.findById(o.getSellerId()).ifPresent(s -> ratingsFor.computeIfAbsent(key(ratingsFor, s), x -> new ArrayList<>()).add(stars));
        }
    }

    private static User key(Map<User, List<Integer>> map, User u) {
        for (User k : map.keySet()) if (k.getId().equals(u.getId())) return k;
        return u;
    }

    private String pick(String... options) { return options[rnd.nextInt(options.length)]; }
}
