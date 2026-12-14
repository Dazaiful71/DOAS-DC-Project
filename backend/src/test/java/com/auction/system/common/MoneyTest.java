package com.auction.system.common;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class MoneyTest {
    @Test
    void groupsDigitsTheIndianWay() {
        assertThat(Money.inr(new BigDecimal("999"))).isEqualTo("₹999");
        assertThat(Money.inr(new BigDecimal("1000"))).isEqualTo("₹1,000");
        assertThat(Money.inr(new BigDecimal("15250.00"))).isEqualTo("₹15,250");
        assertThat(Money.inr(new BigDecimal("1250000"))).isEqualTo("₹12,50,000");
        assertThat(Money.inr(new BigDecimal("98765432.4"))).isEqualTo("₹9,87,65,432");
        assertThat(Money.inr(new BigDecimal("-500"))).isEqualTo("-₹500");
    }
}
