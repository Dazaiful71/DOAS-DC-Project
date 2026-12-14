package com.auction.system.service;

import com.auction.system.common.ApiException;
import com.auction.system.domain.BidKind;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BidEngineTest {
    static final UUID A = UUID.randomUUID(), B = UUID.randomUUID(), C = UUID.randomUUID();

    static BigDecimal d(long v) { return BigDecimal.valueOf(v).setScale(2); }

    static BidEngine.State fresh(long start) { return new BidEngine.State(d(start), d(start), 0, null, null, null); }

    static BidEngine.State after(BidEngine.State s, BidEngine.Outcome o) {
        return new BidEngine.State(s.startingPrice(), o.newPrice(), s.bidCount() + o.bids().size(), o.newLeaderId(), o.newLeaderMax(), s.customIncrement());
    }

    @Test void firstBidMustMeetStartingPrice() {
        assertThatThrownBy(() -> BidEngine.apply(fresh(1000), A, d(999), null, BidKind.MANUAL))
                .isInstanceOf(ApiException.class).hasMessageContaining("Minimum bid is ₹1,000");
        var o = BidEngine.apply(fresh(1000), A, d(1000), null, BidKind.MANUAL);
        assertThat(o.newPrice()).isEqualByComparingTo("1000");
        assertThat(o.newLeaderId()).isEqualTo(A);
        assertThat(o.bids()).hasSize(1);
    }

    @Test void tieredIncrements() {
        assertThat(BidEngine.increment(d(100), null)).isEqualByComparingTo("10");
        assertThat(BidEngine.increment(d(1500), null)).isEqualByComparingTo("25");
        assertThat(BidEngine.increment(d(5000), null)).isEqualByComparingTo("100");
        assertThat(BidEngine.increment(d(20000), null)).isEqualByComparingTo("250");
        assertThat(BidEngine.increment(d(100000), null)).isEqualByComparingTo("500");
        assertThat(BidEngine.increment(d(500000), null)).isEqualByComparingTo("1000");
        assertThat(BidEngine.increment(d(500000), d(7))).isEqualByComparingTo("7");
    }

    @Test void nextBidMustBeatPriceByIncrement() {
        var s = after(fresh(1000), BidEngine.apply(fresh(1000), A, d(1000), null, BidKind.MANUAL));
        assertThat(BidEngine.minNextBid(s)).isEqualByComparingTo("1025");
        assertThatThrownBy(() -> BidEngine.apply(s, B, d(1020), null, BidKind.MANUAL)).hasMessageContaining("₹1,025");
    }

    @Test void proxyMaxDefendsAgainstLowerChallenger() {
        var s0 = fresh(1000);
        var s1 = after(s0, BidEngine.apply(s0, A, d(1000), d(5000), BidKind.AUTO));
        var o = BidEngine.apply(s1, B, d(2000), null, BidKind.MANUAL);
        assertThat(o.newLeaderId()).isEqualTo(A);
        assertThat(o.bidderLeads()).isFalse();
        assertThat(o.outbidUserId()).isEqualTo(B);
        assertThat(o.newPrice()).isEqualByComparingTo("2100"); // one increment above B, below A max
        assertThat(o.newLeaderMax()).isEqualByComparingTo("5000");
        assertThat(o.bids()).hasSize(2);
    }

    @Test void challengerAboveProxyWinsAtOneIncrementOverOldMax() {
        var s0 = fresh(1000);
        var s1 = after(s0, BidEngine.apply(s0, A, d(1000), d(3000), BidKind.AUTO));
        var o = BidEngine.apply(s1, B, d(1100), d(10000), BidKind.AUTO);
        assertThat(o.newLeaderId()).isEqualTo(B);
        assertThat(o.newPrice()).isEqualByComparingTo("3100"); // 3000 + 100 (tier for 3000)
        assertThat(o.outbidUserId()).isEqualTo(A);
    }

    @Test void equalMaximumsGoToEarlierBidder() {
        var s0 = fresh(1000);
        var s1 = after(s0, BidEngine.apply(s0, A, d(1000), d(4000), BidKind.AUTO));
        var o = BidEngine.apply(s1, B, d(4000), null, BidKind.MANUAL);
        assertThat(o.newLeaderId()).isEqualTo(A);
        assertThat(o.newPrice()).isEqualByComparingTo("4000");
    }

    @Test void leaderCanRaiseOwnMaxWithoutMovingPrice() {
        var s0 = fresh(1000);
        var s1 = after(s0, BidEngine.apply(s0, A, d(1000), d(2000), BidKind.AUTO));
        var o = BidEngine.apply(s1, A, d(1025), d(9000), BidKind.AUTO);
        assertThat(o.newPrice()).isEqualByComparingTo("1000");
        assertThat(o.newLeaderMax()).isEqualByComparingTo("9000");
        assertThat(o.bids()).isEmpty();
        assertThatThrownBy(() -> BidEngine.apply(after(s1, o), A, d(1025), null, BidKind.MANUAL)).hasMessageContaining("already");
    }

    @Test void longBiddingWarStaysConsistent() {
        var s = fresh(500);
        UUID[] people = {A, B, C};
        for (int i = 0; i < 200; i++) {
            UUID who = people[i % 3];
            if (who.equals(s.leaderId())) continue;
            var min = BidEngine.minNextBid(s);
            var o = BidEngine.apply(s, who, min, i % 5 == 0 ? min.add(d(300)) : null, BidKind.MANUAL);
            assertThat(o.newPrice()).isGreaterThanOrEqualTo(s.currentPrice());
            assertThat(o.newLeaderMax()).isGreaterThanOrEqualTo(o.newPrice());
            s = after(s, o);
        }
        assertThat(s.currentPrice()).isGreaterThan(d(500));
    }

    /** The worked example in the README's "Proxy bidding" table. */
    @Test void readmeProxyExample() {
        var s0 = fresh(1000);
        var o1 = BidEngine.apply(s0, A, d(1000), d(2000), BidKind.AUTO);
        assertThat(o1.newPrice()).isEqualByComparingTo("1000");
        var s1 = after(s0, o1);
        var o2 = BidEngine.apply(s1, B, d(1200), null, BidKind.MANUAL);
        assertThat(o2.newLeaderId()).isEqualTo(A);
        assertThat(o2.newPrice()).isEqualByComparingTo("1225");
        var s2 = after(s1, o2);
        var o3 = BidEngine.apply(s2, B, d(1800), d(2500), BidKind.AUTO);
        assertThat(o3.newLeaderId()).isEqualTo(B);
        assertThat(o3.newPrice()).isEqualByComparingTo("2100");
        var s3 = after(s2, o3);
        var o4 = BidEngine.apply(s3, A, d(2200), d(3000), BidKind.AUTO);
        assertThat(o4.newLeaderId()).isEqualTo(A);
        assertThat(o4.newPrice()).isEqualByComparingTo("2600");
    }
}
