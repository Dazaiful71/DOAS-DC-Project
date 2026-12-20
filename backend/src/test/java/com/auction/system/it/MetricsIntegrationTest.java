package com.auction.system.it;

import com.auction.system.cluster.TwoPhaseCommitService;
import com.auction.system.common.ApiException;
import com.auction.system.domain.Auction;
import com.auction.system.domain.BidKind;
import com.auction.system.security.AuthUser;
import com.auction.system.service.BidService;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** The metrics the Grafana dashboard is built on are actually recorded. */
class MetricsIntegrationTest extends IntegrationTest {

    @Autowired MeterRegistry registry;
    @Autowired BidService bidService;
    @Autowired TwoPhaseCommitService twoPc;

    private double count(String name, String... tags) {
        var c = registry.find(name).tags(tags).counter();
        return c == null ? 0 : c.count();
    }

    private long timerCount(String name, String... tags) {
        var t = registry.find(name).tags(tags).timer();
        return t == null ? 0 : t.count();
    }

    @Test
    void bidsLocksAndTwoPhaseCommitsAreMeasured() {
        AuthUser seller = newUser(), bidder = newUser();
        Auction a = newAuction(seller, 1000, Instant.now().plus(Duration.ofHours(1)));
        double bidsBefore = count("doas_bids");
        long acceptedBefore = timerCount("doas_bid_latency", "outcome", "accepted");
        long tooLowBefore = timerCount("doas_bid_latency", "outcome", "BID_TOO_LOW");
        long commitsBefore = timerCount("doas_two_pc", "decision", "COMMITTED");

        bidService.placeBid(bidder, a.getId(), rs(1000), null, BidKind.MANUAL);
        assertThat(catchThrowable(() -> bidService.placeBid(newUser(), a.getId(), rs(1001), null, BidKind.MANUAL)))
                .isInstanceOf(ApiException.class);
        expire(a);
        twoPc.closeAuction(a.getId(), "metrics test");

        assertThat(count("doas_bids")).isEqualTo(bidsBefore + 1);
        assertThat(timerCount("doas_bid_latency", "outcome", "accepted")).isEqualTo(acceptedBefore + 1);
        assertThat(timerCount("doas_bid_latency", "outcome", "BID_TOO_LOW")).isEqualTo(tooLowBefore + 1);
        assertThat(timerCount("doas_lock_wait", "acquired", "true")).isPositive();
        assertThat(timerCount("doas_two_pc", "decision", "COMMITTED")).isEqualTo(commitsBefore + 1);
        assertThat(count("doas_cluster_events", "type", "TWO_PC_COMMIT")).isPositive();
    }

    @Test
    void clusterGaugesReflectThisNode() {
        assertThat(registry.get("doas_is_leader").gauge().value()).isEqualTo(1.0);
        assertThat(registry.get("doas_leader_id").gauge().value()).isEqualTo(1.0);
        assertThat(registry.get("doas_epoch").gauge().value()).isPositive();
        assertThat(registry.get("doas_peers_alive").gauge().value()).isZero();
        assertThat(registry.get("doas_frozen_auctions").gauge().value()).isZero();
    }
}
