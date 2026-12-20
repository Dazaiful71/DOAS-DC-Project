package com.auction.system.it;

import com.auction.system.common.ApiException;
import com.auction.system.domain.Auction;
import com.auction.system.domain.Bid;
import com.auction.system.domain.BidKind;
import com.auction.system.domain.Notification;
import com.auction.system.repo.BidRepository;
import com.auction.system.repo.NotificationRepository;
import com.auction.system.security.AuthUser;
import com.auction.system.service.AuctionService;
import com.auction.system.service.BidService;
import com.auction.system.service.WalletService;
import com.auction.system.web.dto.Views;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The bid path end to end: Redis lock, fencing, row lock, proxy rules, anti-sniping and funds checks. */
class BiddingIntegrationTest extends IntegrationTest {

    @Autowired BidService bidService;
    @Autowired BidRepository bidRepo;
    @Autowired NotificationRepository notificationRepo;
    @Autowired WalletService wallet;
    @Autowired AuctionService auctionService;

    @Test
    void concurrentBidsFromManyThreadsLeaveAConsistentAuction() throws Exception {
        AuthUser seller = newUser();
        List<AuthUser> bidders = List.of(newUser(), newUser(), newUser(), newUser());
        Auction a = newAuction(seller, 100, Instant.now().plus(Duration.ofHours(1)), null, rs(10));

        int threads = 16, attemptsPerThread = 12;
        AtomicInteger accepted = new AtomicInteger();
        Map<String, AtomicInteger> rejected = new ConcurrentHashMap<>();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        for (int t = 0; t < threads; t++) {
            AuthUser me = bidders.get(t % bidders.size());
            pool.submit(() -> {
                start.await();
                for (int i = 0; i < attemptsPerThread; i++) {
                    BigDecimal current = reload(a).getCurrentPrice();
                    BigDecimal amount = current.add(rs(10L * ThreadLocalRandom.current().nextInt(1, 4)));
                    try {
                        Views.BidResult r = bidService.placeBid(me, a.getId(), amount, null, BidKind.MANUAL);
                        accepted.addAndGet(r.placed().size()); // a call may place 0 (raised max) or 2 (proxy reply)
                    } catch (ApiException e) {
                        rejected.computeIfAbsent(e.code(), k -> new AtomicInteger()).incrementAndGet();
                    }
                }
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(2, TimeUnit.MINUTES)).isTrue();

        Auction end = reload(a);
        List<Bid> bids = bidRepo.findByAuctionIdOrderByCreatedAtAsc(a.getId());
        List<Bid> byLamport = bids.stream().sorted((x, y) -> Long.compare(x.getLamport(), y.getLamport())).toList();

        assertThat(accepted.get()).as("some bids must get through").isPositive();
        // Every accepted bid is stored exactly once and the counter agrees.
        assertThat(bids).hasSize(accepted.get());
        assertThat(end.getBidCount()).isEqualTo(accepted.get());
        // Lamport timestamps are unique, and in that order every request beat the one before it. Inside
        // one request (same fence) a tie is allowed: a challenger matching the leader's raised maximum
        // records a bid at that price and the leader's proxy answers at the same price.
        assertThat(byLamport.stream().map(Bid::getLamport).distinct().count()).isEqualTo(bids.size());
        for (int i = 1; i < byLamport.size(); i++) {
            Bid prev = byLamport.get(i - 1), cur = byLamport.get(i);
            assertThat(cur.getFenceToken()).isGreaterThanOrEqualTo(prev.getFenceToken());
            if (cur.getFenceToken() == prev.getFenceToken()) {
                assertThat(cur.getAmount()).isGreaterThanOrEqualTo(prev.getAmount());
            } else {
                assertThat(cur.getAmount()).isGreaterThan(prev.getAmount());
            }
        }
        // The auction row reflects the last bid.
        Bid last = byLamport.getLast();
        assertThat(end.getCurrentPrice()).isEqualByComparingTo(last.getAmount());
        assertThat(end.getLeaderId()).isEqualTo(last.getBidderId());
        // Only the expected, harmless rejections happen under contention.
        assertThat(rejected.keySet()).isSubsetOf("BID_TOO_LOW", "ALREADY_LEADING", "BUSY", "STALE_LOCK");
    }

    @Test
    void proxyBidDefendsTheLeaderAndTellsTheChallenger() {
        AuthUser seller = newUser(), alice = newUser(), bob = newUser();
        Auction a = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));

        bidService.placeBid(alice, a.getId(), rs(1000), rs(5000), BidKind.MANUAL);
        Views.BidResult r = bidService.placeBid(bob, a.getId(), rs(2000), null, BidKind.MANUAL);

        assertThat(r.leading()).isFalse();
        Auction end = reload(a);
        assertThat(end.getLeaderId()).isEqualTo(alice.id());
        assertThat(end.getCurrentPrice()).isEqualByComparingTo("2100"); // one ₹100 step above Bob
        assertThat(end.getLeaderMax()).isEqualByComparingTo("5000");    // Alice's secret max is kept
        List<Notification> bobsInbox = notificationRepo.findByUserIdOrderByCreatedAtDesc(bob.id(), PageRequest.of(0, 10));
        assertThat(bobsInbox).extracting(Notification::getType).contains("OUTBID");
    }

    @Test
    void lateBidExtendsTheDeadline() {
        AuthUser seller = newUser(), bidder = newUser();
        Instant end = Instant.now().plusSeconds(60).truncatedTo(ChronoUnit.MILLIS); // Postgres keeps microseconds
        Auction a = newAuction(seller, 500, end);

        Views.BidResult r = bidService.placeBid(bidder, a.getId(), rs(500), null, BidKind.MANUAL);

        assertThat(r.extended()).isTrue();
        Auction after = reload(a);
        assertThat(after.getExtensionCount()).isEqualTo(1);
        assertThat(Duration.between(end, after.getEndTime()).toSeconds()).isEqualTo(120);
    }

    @Test
    void earlyBidDoesNotExtend() {
        AuthUser seller = newUser(), bidder = newUser();
        Auction a = newAuction(seller, 500, Instant.now().plus(Duration.ofHours(1)));

        assertThat(bidService.placeBid(bidder, a.getId(), rs(500), null, BidKind.MANUAL).extended()).isFalse();
        assertThat(reload(a).getExtensionCount()).isZero();
    }

    @Test
    void bidBeyondTheWalletIsRefused() {
        AuthUser seller = newUser(), bidder = newUser(); // welcome credit is ₹25,000
        Auction a = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));

        assertThatThrownBy(() -> bidService.placeBid(bidder, a.getId(), rs(30_000), null, BidKind.MANUAL))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("INSUFFICIENT_FUNDS"));
        assertThat(reload(a).getBidCount()).isZero();
    }

    @Test
    void moneyBackingOneLeadCannotBeCommittedTwice() {
        AuthUser seller = newUser(), bidder = newUser();
        Auction first = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));
        Auction second = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));

        bidService.placeBid(bidder, first.getId(), rs(1000), rs(20_000), BidKind.MANUAL);

        // ₹20,000 of the ₹25,000 is held by the first lead, so a ₹10,000 max elsewhere is too much.
        assertThatThrownBy(() -> bidService.placeBid(bidder, second.getId(), rs(1000), rs(10_000), BidKind.MANUAL))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("INSUFFICIENT_FUNDS"));
        // ...and it cannot be withdrawn either.
        assertThatThrownBy(() -> wallet.withdraw(bidder.id(), rs(10_000)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("INSUFFICIENT_FUNDS"));
        assertThat(wallet.view(bidder.id()).held()).isEqualByComparingTo("20000");
    }

    @Test
    void sellerCannotBidOnTheirOwnListing() {
        AuthUser seller = newUser();
        Auction a = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));

        assertThatThrownBy(() -> bidService.placeBid(seller, a.getId(), rs(1000), null, BidKind.MANUAL))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("FORBIDDEN"));
    }

    @Test
    void writerWithAStaleFencingTokenIsRefused() {
        AuthUser seller = newUser(), bidder = newUser();
        Auction a = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));
        // Pretend a newer lock holder already wrote this row with a much higher fence.
        Auction row = reload(a);
        row.setFenceToken(Long.MAX_VALUE / 2);
        auctions.save(row);

        assertThatThrownBy(() -> bidService.placeBid(bidder, a.getId(), rs(1000), null, BidKind.MANUAL))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("STALE_LOCK"));
        assertThat(bidRepo.countByAuctionId(a.getId())).isZero();
    }

    @Test
    void buyNowEndsTheAuctionImmediately() {
        AuthUser seller = newUser(), buyer = newUser();
        Auction a = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));
        Auction row = reload(a);
        row.setBuyNowPrice(rs(4000));
        auctions.save(row);

        Views.BidResult r = bidService.buyNow(buyer, a.getId());

        assertThat(r.leading()).isTrue();
        Auction after = reload(a);
        assertThat(after.getLeaderId()).isEqualTo(buyer.id());
        assertThat(after.getCurrentPrice()).isEqualByComparingTo("4000");
        assertThat(after.getEndTime()).isBeforeOrEqualTo(Instant.now());
        assertThatThrownBy(() -> bidService.placeBid(newUser(), a.getId(), rs(5000), null, BidKind.MANUAL))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ENDED"));
    }

    @Test
    void unknownAuctionIsNotFound() {
        assertThatThrownBy(() -> bidService.placeBid(newUser(), UUID.randomUUID(), rs(1000), null, BidKind.MANUAL))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("NOT_FOUND"));
    }

    @Test
    void pageViewsDuringBiddingNeverFailOrOverwriteThePrice() throws Exception {
        // Regression: counting a view used to write the whole stale auction row back, so views
        // racing bids failed the optimistic version check (HTTP 500 on busy lots).
        AuthUser seller = newUser();
        List<AuthUser> bidders = List.of(newUser(), newUser());
        Auction a = newAuction(seller, 100, Instant.now().plus(Duration.ofHours(1)), null, rs(10));
        AtomicInteger viewErrors = new AtomicInteger(), views = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        for (int t = 0; t < 6; t++) {
            pool.submit(() -> {
                start.await();
                for (int i = 0; i < 40; i++) {
                    try {
                        auctionService.get(a.getId(), null);
                        views.incrementAndGet();
                    } catch (Exception e) {
                        viewErrors.incrementAndGet();
                    }
                }
                return null;
            });
        }
        for (int t = 0; t < 2; t++) {
            AuthUser me = bidders.get(t);
            pool.submit(() -> {
                start.await();
                for (int i = 0; i < 25; i++) {
                    try {
                        bidService.placeBid(me, a.getId(), reload(a).getCurrentPrice().add(rs(10)), null, BidKind.MANUAL);
                    } catch (ApiException ignored) {
                    }
                }
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(2, TimeUnit.MINUTES)).isTrue();

        assertThat(viewErrors.get()).isZero();
        Auction end = reload(a);
        assertThat(end.getViewCount()).isEqualTo(views.get());
        Bid last = bidRepo.findByAuctionIdOrderByCreatedAtAsc(a.getId()).stream()
                .max((x, y) -> Long.compare(x.getFenceToken(), y.getFenceToken())).orElseThrow();
        assertThat(end.getCurrentPrice()).isEqualByComparingTo(last.getAmount());
    }
}
