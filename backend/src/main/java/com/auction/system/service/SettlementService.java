package com.auction.system.service;

import com.auction.system.common.Money;
import com.auction.system.cluster.EventBus;
import com.auction.system.config.AppProperties;
import com.auction.system.domain.AgentStatus;
import com.auction.system.domain.Auction;
import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.OrderStatus;
import com.auction.system.domain.PurchaseOrder;
import com.auction.system.domain.User;
import com.auction.system.domain.WalletTxType;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.BidAgentRepository;
import com.auction.system.repo.OrderRepository;
import com.auction.system.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.UUID;

/**
 * Commit action of the auction-close 2PC: decides the winner, checks the reserve, moves the winning
 * amount from the buyer's wallet into platform escrow and opens an order, all in one DB transaction.
 */
@Service
@RequiredArgsConstructor
public class SettlementService {
    private final AuctionRepository auctions;
    private final UserRepository users;
    private final OrderRepository orders;
    private final BidAgentRepository agents;
    private final WalletService wallet;
    private final NotificationService notifications;
    private final ViewMapper views;
    private final EventBus bus;
    private final AppProperties props;

    @Transactional
    public String settle(UUID auctionId, String txId) {
        Auction a = auctions.lockById(auctionId).orElseThrow();
        if (a.getStatus() != AuctionStatus.ACTIVE) return "already " + a.getStatus();
        String outcome;
        UUID leader = a.getLeaderId();
        if (leader != null && a.getBidCount() > 0 && a.reserveMet()) {
            BigDecimal price = a.getCurrentPrice();
            User buyer = users.lockById(leader).orElseThrow();
            PurchaseOrder o = new PurchaseOrder();
            o.setAuctionId(a.getId());
            o.setBuyerId(buyer.getId());
            o.setSellerId(a.getSellerId());
            o.setAmount(price);
            o.setFee(price.multiply(props.auction().platformFeePercent()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
            a.setStatus(AuctionStatus.SOLD);
            a.setWinnerId(buyer.getId());
            a.setFinalPrice(price);
            a.setLeaderMax(null);
            if (buyer.getBalance().compareTo(price) >= 0) {
                wallet.apply(buyer, WalletTxType.PURCHASE, price.negate(), "Won: " + a.getTitle() + " (held in escrow)");
                o.setStatus(OrderStatus.PAID);
                outcome = "SOLD for " + Money.inr(price);
            } else {
                o.setStatus(OrderStatus.PAYMENT_FAILED);
                outcome = "SOLD but payment failed";
            }
            orders.save(o);
            auctions.save(a);
            notifications.notify(buyer.getId(), "WON", "You won " + a.getTitle() + "!",
                    o.getStatus() == OrderStatus.PAID
                            ? "Paid " + Money.inr(price) + " into escrow. The seller has been asked to ship."
                            : "We couldn't take payment. Please top up your wallet and contact support.",
                    "/orders");
            notifications.notify(a.getSellerId(), "SOLD", "Sold! " + a.getTitle(),
                    "Final price " + Money.inr(price) + ". Ship the item and add tracking to get paid.", "/orders");
        } else {
            a.setStatus(AuctionStatus.UNSOLD);
            a.setLeaderMax(null);
            auctions.save(a);
            boolean reserveMissed = leader != null && !a.reserveMet();
            outcome = reserveMissed ? "UNSOLD (reserve not met)" : "UNSOLD (no bids)";
            notifications.notify(a.getSellerId(), "UNSOLD", "Your auction ended without a sale",
                    "\"" + a.getTitle() + "\" " + (reserveMissed ? "didn't reach your reserve price." : "received no bids."),
                    "/auctions/" + a.getId());
            if (reserveMissed) {
                notifications.notify(leader, "RESERVE_NOT_MET", "Reserve not met",
                        "\"" + a.getTitle() + "\" ended below the seller's reserve, so no sale happened.", "/auctions/" + a.getId());
            }
        }
        agents.findByAuctionId(a.getId()).forEach(ag -> {
            if (ag.getStatus() == AgentStatus.ACTIVE || ag.getStatus() == AgentStatus.PAUSED) {
                ag.setStatus(ag.getUserId().equals(a.getWinnerId()) ? AgentStatus.WON : AgentStatus.LOST);
                agents.save(ag);
            }
        });
        bus.publish("auction", "/topic/auctions/" + a.getId(), views.auction(a, null));
        bus.publish("feed", "/topic/feed", Map.of("type", a.getStatus() == AuctionStatus.SOLD ? "SOLD" : "ENDED",
                "auctionId", a.getId(), "title", a.getTitle(), "price", a.getCurrentPrice(),
                "imageUrl", AuctionService.firstImage(a), "txId", txId));
        return outcome;
    }
}
