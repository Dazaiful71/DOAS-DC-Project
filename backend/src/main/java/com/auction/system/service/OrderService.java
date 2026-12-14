package com.auction.system.service;

import com.auction.system.common.Money;
import com.auction.system.common.ApiException;
import com.auction.system.domain.Auction;
import com.auction.system.domain.OrderStatus;
import com.auction.system.domain.PurchaseOrder;
import com.auction.system.domain.Rating;
import com.auction.system.domain.User;
import com.auction.system.domain.WalletTxType;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.OrderRepository;
import com.auction.system.repo.RatingRepository;
import com.auction.system.repo.UserRepository;
import com.auction.system.security.AuthUser;
import com.auction.system.web.dto.Views;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Escrow lifecycle: PAID (funds held by the platform) -> SHIPPED -> COMPLETED (released to seller minus fee).
 * A buyer can dispute; an admin then refunds the buyer or releases to the seller.
 */
@Service
@RequiredArgsConstructor
public class OrderService {
    private final OrderRepository orders;
    private final AuctionRepository auctions;
    private final UserRepository users;
    private final RatingRepository ratings;
    private final WalletService wallet;
    private final NotificationService notifications;
    private final ViewMapper views;

    public List<Views.OrderView> mine(AuthUser me) {
        List<PurchaseOrder> list = new ArrayList<>(orders.findByBuyerIdOrderByCreatedAtDesc(me.id()));
        list.addAll(orders.findBySellerIdOrderByCreatedAtDesc(me.id()));
        list.sort(Comparator.comparing(PurchaseOrder::getCreatedAt).reversed());
        return views(list, me);
    }

    public List<Views.OrderView> disputes(AuthUser admin) {
        return views(orders.findByStatusOrderByUpdatedAtDesc(OrderStatus.DISPUTED), admin);
    }

    public Views.OrderView get(AuthUser me, UUID id) {
        PurchaseOrder o = orders.findById(id).orElseThrow(() -> ApiException.notFound("Order"));
        if (!me.isAdmin() && !me.id().equals(o.getBuyerId()) && !me.id().equals(o.getSellerId())) throw ApiException.notFound("Order");
        return views(List.of(o), me).get(0);
    }

    @Transactional
    public Views.OrderView ship(AuthUser me, UUID id, String tracking) {
        PurchaseOrder o = orders.findById(id).orElseThrow(() -> ApiException.notFound("Order"));
        if (!o.getSellerId().equals(me.id())) throw ApiException.forbidden("Only the seller can mark this as shipped");
        if (o.getStatus() != OrderStatus.PAID) throw ApiException.conflict("BAD_STATE", "Order can't be shipped in state " + o.getStatus());
        o.setStatus(OrderStatus.SHIPPED);
        o.setTracking(tracking == null || tracking.isBlank() ? null : tracking.trim());
        o.setShippedAt(Instant.now());
        orders.save(o);
        notifications.notify(o.getBuyerId(), "SHIPPED", "Your item is on the way",
                title(o) + (o.getTracking() != null ? " - tracking " + o.getTracking() : ""), "/orders");
        return get(me, id);
    }

    @Transactional
    public Views.OrderView confirm(AuthUser me, UUID id) {
        PurchaseOrder o = orders.findById(id).orElseThrow(() -> ApiException.notFound("Order"));
        if (!o.getBuyerId().equals(me.id())) throw ApiException.forbidden("Only the buyer can confirm delivery");
        if (o.getStatus() != OrderStatus.SHIPPED && o.getStatus() != OrderStatus.PAID) {
            throw ApiException.conflict("BAD_STATE", "Order can't be completed in state " + o.getStatus());
        }
        release(o, "Buyer confirmed delivery");
        return get(me, id);
    }

    @Transactional
    public Views.OrderView dispute(AuthUser me, UUID id, String reason) {
        PurchaseOrder o = orders.findById(id).orElseThrow(() -> ApiException.notFound("Order"));
        if (!o.getBuyerId().equals(me.id())) throw ApiException.forbidden("Only the buyer can open a dispute");
        if (o.getStatus() != OrderStatus.PAID && o.getStatus() != OrderStatus.SHIPPED) {
            throw ApiException.conflict("BAD_STATE", "This order can't be disputed");
        }
        o.setStatus(OrderStatus.DISPUTED);
        o.setNote(reason.trim());
        orders.save(o);
        notifications.notify(o.getSellerId(), "DISPUTE", "A buyer opened a dispute", title(o) + ": " + reason, "/orders");
        return get(me, id);
    }

    @Transactional
    public Views.OrderView resolve(AuthUser admin, UUID id, String outcome, String note) {
        PurchaseOrder o = orders.findById(id).orElseThrow(() -> ApiException.notFound("Order"));
        if (o.getStatus() != OrderStatus.DISPUTED) throw ApiException.conflict("BAD_STATE", "Order is not disputed");
        if ("REFUND".equals(outcome)) {
            User buyer = users.lockById(o.getBuyerId()).orElseThrow();
            wallet.apply(buyer, WalletTxType.REFUND, o.getAmount(), "Refund: " + title(o));
            o.setStatus(OrderStatus.REFUNDED);
            o.setNote(note);
            o.setCompletedAt(Instant.now());
            orders.save(o);
            notifications.notify(o.getBuyerId(), "REFUND", "You've been refunded", title(o), "/orders");
            notifications.notify(o.getSellerId(), "REFUND", "Dispute resolved in the buyer's favour", title(o), "/orders");
        } else {
            release(o, note == null ? "Released by support" : note);
        }
        return get(admin, id);
    }

    private void release(PurchaseOrder o, String note) {
        User seller = users.lockById(o.getSellerId()).orElseThrow();
        wallet.apply(seller, WalletTxType.SALE, o.getAmount(), "Sale: " + title(o));
        if (o.getFee().signum() > 0) wallet.apply(seller, WalletTxType.FEE, o.getFee().negate(), "Platform fee: " + title(o));
        o.setStatus(OrderStatus.COMPLETED);
        o.setNote(note);
        o.setCompletedAt(Instant.now());
        orders.save(o);
        notifications.notify(o.getSellerId(), "PAID_OUT", "Funds released",
                Money.inr(o.getAmount().subtract(o.getFee())) + " for " + title(o) + " is in your wallet.", "/wallet");
        notifications.notify(o.getBuyerId(), "COMPLETED", "Order complete", "Leave a rating for the seller of " + title(o), "/orders");
    }

    @Transactional
    public Views.OrderView rate(AuthUser me, UUID id, int stars, String comment) {
        PurchaseOrder o = orders.findById(id).orElseThrow(() -> ApiException.notFound("Order"));
        boolean buyer = o.getBuyerId().equals(me.id());
        if (!buyer && !o.getSellerId().equals(me.id())) throw ApiException.forbidden("Not your order");
        if (o.getStatus() != OrderStatus.COMPLETED) throw ApiException.conflict("BAD_STATE", "You can rate once the order is complete");
        if (ratings.existsByOrderIdAndRaterId(id, me.id())) throw ApiException.conflict("ALREADY_RATED", "You already rated this order");
        Rating r = new Rating();
        r.setOrderId(id);
        r.setRaterId(me.id());
        r.setRateeId(buyer ? o.getSellerId() : o.getBuyerId());
        r.setStars(stars);
        r.setComment(comment == null ? null : comment.trim());
        ratings.save(r);
        User ratee = users.lockById(r.getRateeId()).orElseThrow();
        Double avg = ratings.average(ratee.getId());
        ratee.setRatingAvg(BigDecimal.valueOf(avg == null ? 0 : avg).setScale(2, RoundingMode.HALF_UP));
        ratee.setRatingCount((int) ratings.countByRateeId(ratee.getId()));
        users.save(ratee);
        notifications.notify(ratee.getId(), "RATED", "You received a " + stars + "-star rating", title(o), "/profile/" + ratee.getId());
        return get(me, id);
    }

    private String title(PurchaseOrder o) {
        return auctions.findById(o.getAuctionId()).map(Auction::getTitle).orElse("your order");
    }

    private List<Views.OrderView> views(List<PurchaseOrder> list, AuthUser me) {
        Set<UUID> userIds = new HashSet<>();
        list.forEach(o -> { userIds.add(o.getBuyerId()); userIds.add(o.getSellerId()); });
        Map<UUID, Views.UserSummary> people = views.summaries(userIds);
        Map<UUID, Auction> byAuction = auctions.findAllById(list.stream().map(PurchaseOrder::getAuctionId).toList())
                .stream().collect(Collectors.toMap(Auction::getId, Function.identity()));
        return list.stream().map(o -> {
            Auction a = byAuction.get(o.getAuctionId());
            boolean iAmBuyer = me.id().equals(o.getBuyerId());
            Integer myRating = ratings.findByOrderId(o.getId()).stream().filter(r -> r.getRaterId().equals(me.id()))
                    .map(Rating::getStars).findFirst().orElse(null);
            return new Views.OrderView(o.getId(), o.getAuctionId(), a == null ? "" : a.getTitle(),
                    a == null ? null : AuctionService.firstImage(a), people.get(o.getBuyerId()), people.get(o.getSellerId()),
                    o.getAmount(), o.getFee(), o.getStatus().name(), o.getTracking(), o.getNote(), o.getCreatedAt(),
                    o.getShippedAt(), o.getCompletedAt(), iAmBuyer,
                    o.getStatus() == OrderStatus.COMPLETED && myRating == null && (iAmBuyer || me.id().equals(o.getSellerId())),
                    myRating);
        }).toList();
    }
}
