package com.auction.system.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Formats rupee amounts for people to read, with Indian digit grouping: 1250000 becomes "₹12,50,000". */
public final class Money {
    private Money() {}

    public static String inr(BigDecimal amount) {
        if (amount == null) return "₹0";
        BigDecimal v = amount.setScale(0, RoundingMode.HALF_UP);
        String digits = v.abs().toPlainString();
        StringBuilder out = new StringBuilder();
        int n = digits.length();
        if (n <= 3) {
            out.append(digits);
        } else {
            String head = digits.substring(0, n - 3);
            StringBuilder grouped = new StringBuilder();
            for (int i = head.length(); i > 0; i -= 2) {
                grouped.insert(0, head.substring(Math.max(0, i - 2), i));
                if (i - 2 > 0) grouped.insert(0, ',');
            }
            out.append(grouped).append(',').append(digits.substring(n - 3));
        }
        return (v.signum() < 0 ? "-₹" : "₹") + out;
    }
}
