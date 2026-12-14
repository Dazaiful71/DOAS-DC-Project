package com.auction.system.web;

import com.auction.system.security.CurrentUser;
import com.auction.system.service.AuctionService;
import com.auction.system.service.NotificationService;
import com.auction.system.service.OrderService;
import com.auction.system.service.WalletService;
import com.auction.system.web.dto.Requests;
import com.auction.system.web.dto.Views;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Everything about the signed-in user: activity, wallet, notifications and orders. */
@RestController
@RequiredArgsConstructor
public class MeController {
    private final AuctionService auctions;
    private final WalletService wallet;
    private final NotificationService notifications;
    private final OrderService orders;

    @GetMapping("/api/me/bids")
    public List<Views.AuctionView> bids() { return auctions.myBids(CurrentUser.require()); }

    @GetMapping("/api/me/selling")
    public List<Views.AuctionView> selling() { return auctions.selling(CurrentUser.require()); }

    @GetMapping("/api/me/won")
    public List<Views.AuctionView> won() { return auctions.won(CurrentUser.require()); }

    @GetMapping("/api/me/watchlist")
    public List<Views.AuctionView> watchlist() { return auctions.watchlist(CurrentUser.require()); }

    @GetMapping("/api/me/wallet")
    public Views.WalletView wallet() { return wallet.view(CurrentUser.require().id()); }

    @PostMapping("/api/me/wallet/deposit")
    public Views.WalletView deposit(@Valid @RequestBody Requests.Amount r) { return wallet.deposit(CurrentUser.require().id(), r.amount()); }

    @PostMapping("/api/me/wallet/withdraw")
    public Views.WalletView withdraw(@Valid @RequestBody Requests.Amount r) { return wallet.withdraw(CurrentUser.require().id(), r.amount()); }

    @GetMapping("/api/me/notifications")
    public Map<String, Object> notifications() {
        var me = CurrentUser.require();
        return Map.of("items", notifications.list(me.id()), "unread", notifications.unread(me.id()));
    }

    @PostMapping("/api/me/notifications/read-all")
    public void readAll() { notifications.markAllRead(CurrentUser.require().id()); }

    @PostMapping("/api/me/notifications/{id}/read")
    public void read(@PathVariable UUID id) { notifications.markRead(CurrentUser.require().id(), id); }

    @GetMapping("/api/me/orders")
    public List<Views.OrderView> orders() { return orders.mine(CurrentUser.require()); }

    @GetMapping("/api/orders/{id}")
    public Views.OrderView order(@PathVariable UUID id) { return orders.get(CurrentUser.require(), id); }

    @PostMapping("/api/orders/{id}/ship")
    public Views.OrderView ship(@PathVariable UUID id, @Valid @RequestBody(required = false) Requests.Ship r) {
        return orders.ship(CurrentUser.require(), id, r == null ? null : r.tracking());
    }

    @PostMapping("/api/orders/{id}/confirm")
    public Views.OrderView confirm(@PathVariable UUID id) { return orders.confirm(CurrentUser.require(), id); }

    @PostMapping("/api/orders/{id}/dispute")
    public Views.OrderView dispute(@PathVariable UUID id, @Valid @RequestBody Requests.Dispute r) {
        return orders.dispute(CurrentUser.require(), id, r.reason());
    }

    @PostMapping("/api/orders/{id}/rate")
    public Views.OrderView rate(@PathVariable UUID id, @Valid @RequestBody Requests.Rate r) {
        return orders.rate(CurrentUser.require(), id, r.stars(), r.comment());
    }
}
