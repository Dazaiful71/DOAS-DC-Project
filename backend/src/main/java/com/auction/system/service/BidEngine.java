package com.auction.system.service;

import com.auction.system.common.Money;
import com.auction.system.common.ApiException;
import com.auction.system.domain.BidKind;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Pure bidding rules (no I/O), so they can be unit tested exhaustively.
 *
 * Proxy bidding works like the big marketplaces: each bidder may give a secret maximum. The visible
 * price only rises to one increment above the runner-up's maximum, and the system bids automatically
 * for the leader until their maximum is exhausted. Ties go to the earlier bidder.
 */
public final class BidEngine {
    private BidEngine() {}

    public record State(BigDecimal startingPrice, BigDecimal currentPrice, int bidCount, UUID leaderId,
                        BigDecimal leaderMax, BigDecimal customIncrement) {}

    public record PlacedBid(UUID bidderId, BigDecimal amount, BidKind kind) {}

    public record Outcome(BigDecimal newPrice, UUID newLeaderId, BigDecimal newLeaderMax, List<PlacedBid> bids,
                          UUID outbidUserId, boolean bidderLeads, String message) {}

    /** Tiered increments in rupees, unless the seller set a custom one. */
    public static BigDecimal increment(BigDecimal price, BigDecimal custom) {
        if (custom != null && custom.signum() > 0) return custom;
        long p = price.longValue();
        long inc = p < 500 ? 10 : p < 2_000 ? 25 : p < 10_000 ? 100 : p < 50_000 ? 250 : p < 200_000 ? 500 : 1_000;
        return BigDecimal.valueOf(inc).setScale(2, RoundingMode.UNNECESSARY);
    }

    public static BigDecimal minNextBid(State s) {
        if (s.bidCount() == 0 || s.leaderId() == null) return s.startingPrice();
        return s.currentPrice().add(increment(s.currentPrice(), s.customIncrement()));
    }

    public static Outcome apply(State s, UUID bidder, BigDecimal amount, BigDecimal maxAmount, BidKind kind) {
        if (amount == null || amount.signum() <= 0) throw ApiException.badRequest("BID_INVALID", "Bid must be a positive amount");
        BigDecimal max = maxAmount == null ? amount : amount.max(maxAmount);

        if (bidder.equals(s.leaderId())) {
            BigDecimal currentMax = s.leaderMax() == null ? s.currentPrice() : s.leaderMax();
            if (max.compareTo(currentMax) <= 0) {
                throw ApiException.conflict("ALREADY_LEADING", "You're already winning with a maximum of " + Money.inr(currentMax) + ". Enter a higher maximum to raise it.");
            }
            return new Outcome(s.currentPrice(), bidder, max, List.of(), null, true,
                    "You're still in the lead. Your maximum bid is now " + Money.inr(max));
        }

        BigDecimal min = minNextBid(s);
        if (amount.compareTo(min) < 0) {
            throw ApiException.badRequest("BID_TOO_LOW", "Minimum bid is " + Money.inr(min));
        }

        List<PlacedBid> bids = new ArrayList<>();
        if (s.leaderId() == null) {
            bids.add(new PlacedBid(bidder, amount, kind));
            return new Outcome(amount, bidder, max, bids, null, true, "You're the highest bidder");
        }

        BigDecimal leaderMax = s.leaderMax() == null ? s.currentPrice() : s.leaderMax();
        if (max.compareTo(leaderMax) > 0) {
            // Challenger wins: price settles one increment above the old leader's maximum (capped at challenger max).
            BigDecimal price = amount.max(max.min(leaderMax.add(increment(leaderMax, s.customIncrement()))));
            if (leaderMax.compareTo(s.currentPrice()) > 0) {
                bids.add(new PlacedBid(s.leaderId(), leaderMax, BidKind.AUTO));
            }
            bids.add(new PlacedBid(bidder, price, kind));
            return new Outcome(price, bidder, max, bids, s.leaderId(), true, "You're the highest bidder");
        }

        // Leader's proxy defends: challenger's maximum is recorded, leader auto-bids just above it.
        BigDecimal defend = leaderMax.min(max.add(increment(max, s.customIncrement())));
        bids.add(new PlacedBid(bidder, max, kind));
        bids.add(new PlacedBid(s.leaderId(), defend, BidKind.AUTO));
        return new Outcome(defend, s.leaderId(), leaderMax, bids, bidder, false,
                "You were outbid instantly by another bidder's maximum bid");
    }
}
