package com.auction.system.it;

import com.auction.system.cluster.TwoPhaseCommitService;
import com.auction.system.common.ApiException;
import com.auction.system.domain.Auction;
import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.BidKind;
import com.auction.system.domain.OrderStatus;
import com.auction.system.domain.PurchaseOrder;
import com.auction.system.domain.TxLogEntry;
import com.auction.system.domain.WalletTxType;
import com.auction.system.repo.OrderRepository;
import com.auction.system.repo.TxLogRepository;
import com.auction.system.repo.WalletTransactionRepository;
import com.auction.system.security.AuthUser;
import com.auction.system.service.BidService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Closing auctions through two-phase commit: escrow, reserves, idempotency and crash recovery. */
class SettlementIntegrationTest extends IntegrationTest {

    @Autowired BidService bidService;
    @Autowired TwoPhaseCommitService twoPc;
    @Autowired OrderRepository orders;
    @Autowired TxLogRepository txLog;
    @Autowired WalletTransactionRepository walletTxs;

    @Test
    void winnerPaysIntoEscrowAndAnOrderIsOpened() {
        AuthUser seller = newUser(), alice = newUser(), bob = newUser();
        Auction a = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));
        bidService.placeBid(alice, a.getId(), rs(1000), null, BidKind.MANUAL);
        bidService.placeBid(bob, a.getId(), rs(3000), null, BidKind.MANUAL);
        BigDecimal bobBefore = balance(bob), aliceBefore = balance(alice), sellerBefore = balance(seller);
        expire(a);

        assertThat(twoPc.closeAuction(a.getId(), "test")).isEqualTo("COMMITTED");

        Auction end = reload(a);
        assertThat(end.getStatus()).isEqualTo(AuctionStatus.SOLD);
        assertThat(end.getWinnerId()).isEqualTo(bob.id());
        assertThat(end.getFinalPrice()).isEqualByComparingTo("3000");
        // Money leaves the winner into escrow; the loser and seller are untouched until delivery.
        assertThat(balance(bob)).isEqualByComparingTo(bobBefore.subtract(rs(3000)));
        assertThat(balance(alice)).isEqualByComparingTo(aliceBefore);
        assertThat(balance(seller)).isEqualByComparingTo(sellerBefore);
        PurchaseOrder o = orders.findByAuctionId(a.getId()).orElseThrow();
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(o.getAmount()).isEqualByComparingTo("3000");
        assertThat(o.getFee()).isEqualByComparingTo("150"); // 5% platform fee
        assertThat(walletTxs.findByUserIdOrderByCreatedAtDesc(bob.id(), PageRequest.of(0, 1)).getFirst().getType())
                .isEqualTo(WalletTxType.PURCHASE);
        // The decision is durable in the log, with every participant's vote.
        TxLogEntry entry = txLog.findByAuctionIdOrderByIdDesc(a.getId()).getFirst();
        assertThat(entry.getState()).isEqualTo("COMMITTED");
        assertThat(entry.getVotes()).containsEntry("1", "YES");
    }

    @Test
    void reserveNotMetMeansNoSaleAndNoCharge() {
        AuthUser seller = newUser(), bidder = newUser();
        Auction a = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)), rs(10_000), null);
        bidService.placeBid(bidder, a.getId(), rs(2000), null, BidKind.MANUAL);
        BigDecimal before = balance(bidder);
        expire(a);

        assertThat(twoPc.closeAuction(a.getId(), "test")).isEqualTo("COMMITTED");

        assertThat(reload(a).getStatus()).isEqualTo(AuctionStatus.UNSOLD);
        assertThat(balance(bidder)).isEqualByComparingTo(before);
        assertThat(orders.findByAuctionId(a.getId())).isEmpty();
    }

    @Test
    void auctionWithNoBidsEndsUnsold() {
        Auction a = newAuction(newUser(), 1000, Instant.now().plus(Duration.ofHours(1)));
        expire(a);

        twoPc.closeAuction(a.getId(), "test");

        assertThat(reload(a).getStatus()).isEqualTo(AuctionStatus.UNSOLD);
    }

    @Test
    void closingTwiceChargesTheWinnerOnlyOnce() throws Exception {
        AuthUser seller = newUser(), bidder = newUser();
        Auction a = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));
        bidService.placeBid(bidder, a.getId(), rs(2000), null, BidKind.MANUAL);
        BigDecimal before = balance(bidder);
        expire(a);

        // Two coordinators racing to close the same auction (e.g. old and new leader around a failover).
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<String> close = () -> twoPc.closeAuction(a.getId(), "race");
        List<Future<String>> results = pool.invokeAll(List.of(close, close));
        pool.shutdown();
        for (Future<String> f : results) f.get();

        assertThat(reload(a).getStatus()).isEqualTo(AuctionStatus.SOLD);
        assertThat(balance(bidder)).isEqualByComparingTo(before.subtract(rs(2000)));
        assertThat(orders.findByBuyerIdOrderByCreatedAtDesc(bidder.id())).hasSize(1);
    }

    @Test
    void frozenAuctionRefusesBidsUntilTheDecisionArrives() {
        AuthUser seller = newUser(), bidder = newUser();
        Auction a = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));
        String txId = "tx-test-" + UUID.randomUUID().toString().substring(0, 8);

        // Phase 1 on this node: the auction is frozen and the node votes YES.
        assertThat(twoPc.prepareLocal(txId, a.getId(), 1, election.epoch()).yes()).isTrue();
        assertThatThrownBy(() -> bidService.placeBid(bidder, a.getId(), rs(1000), null, BidKind.MANUAL))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("AUCTION_CLOSING"));

        // Coordinator decides ABORT: the auction reopens for bids.
        twoPc.abortLocal(txId);
        assertThat(twoPc.isFrozen(a.getId())).isFalse();
        assertThat(bidService.placeBid(bidder, a.getId(), rs(1000), null, BidKind.MANUAL).leading()).isTrue();
    }

    @Test
    void prepareFromAStaleCoordinatorEpochIsRejected() {
        Auction a = newAuction(newUser(), 1000, Instant.now().plus(Duration.ofHours(1)));

        var vote = twoPc.prepareLocal("tx-stale", a.getId(), 2, election.epoch() - 1);

        assertThat(vote.yes()).isFalse();
        assertThat(vote.reason()).contains("stale coordinator epoch");
        assertThat(twoPc.isFrozen(a.getId())).isFalse();
    }

    @Test
    void participantLeftBlockedByACrashedCoordinatorRecoversFromTheLog() throws Exception {
        Auction a = newAuction(newUser(), 1000, Instant.now().plus(Duration.ofHours(1)));
        String txId = "tx-crash-" + UUID.randomUUID().toString().substring(0, 8);
        twoPc.prepareLocal(txId, a.getId(), 3, election.epoch());
        assertThat(twoPc.isFrozen(a.getId())).isTrue();

        // The coordinator logged its decision and then died before telling anyone.
        TxLogEntry decided = new TxLogEntry();
        decided.setTxId(txId);
        decided.setAuctionId(a.getId());
        decided.setCoordinatorId(3);
        decided.setEpoch(election.epoch());
        decided.setState("ABORTED");
        decided.setDecidedAt(Instant.now());
        txLog.save(decided);

        // After the 2PC timeout the termination protocol reads the log and unblocks the participant.
        Thread.sleep(6_500);
        twoPc.recoverBlocked();

        assertThat(twoPc.isFrozen(a.getId())).isFalse();
    }

    @Test
    void transactionStuckInPrepareIsPresumedAborted() {
        TxLogEntry stuck = new TxLogEntry();
        stuck.setTxId("tx-stuck-" + UUID.randomUUID().toString().substring(0, 8));
        stuck.setAuctionId(newAuction(newUser(), 1000, Instant.now().plus(Duration.ofHours(1))).getId());
        stuck.setCoordinatorId(2);
        stuck.setEpoch(1);
        stuck.setState("PREPARING");
        stuck.setCreatedAt(Instant.now().minusSeconds(120));
        txLog.save(stuck);

        twoPc.recoverBlocked();

        TxLogEntry after = txLog.findByTxId(stuck.getTxId()).orElseThrow();
        assertThat(after.getState()).isEqualTo("ABORTED");
        assertThat(after.getDetail()).contains("presumed abort");
    }
}
