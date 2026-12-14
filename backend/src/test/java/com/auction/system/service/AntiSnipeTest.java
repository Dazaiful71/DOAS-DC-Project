package com.auction.system.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AntiSnipeTest {
    @Test
    void lateBidExtendsUntilTheCapIsReached() {
        assertThat(BidService.extendsDeadline(60, 120, 0, 10)).isTrue();
        assertThat(BidService.extendsDeadline(60, 120, 9, 10)).isTrue();
        assertThat(BidService.extendsDeadline(60, 120, 10, 10)).isFalse();
    }

    @Test
    void earlyBidNeverExtends() {
        assertThat(BidService.extendsDeadline(120, 120, 0, 10)).isFalse();
        assertThat(BidService.extendsDeadline(3600, 120, 0, 0)).isFalse();
    }

    @Test
    void zeroMeansNoLimit() {
        assertThat(BidService.extendsDeadline(30, 120, 500, 0)).isTrue();
    }
}
