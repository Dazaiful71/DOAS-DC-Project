package com.auction.system.web;

import com.auction.system.domain.BidKind;
import com.auction.system.security.AuthUser;
import com.auction.system.security.CurrentUser;
import com.auction.system.service.AuctionService;
import com.auction.system.service.BidService;
import com.auction.system.web.dto.Requests;
import com.auction.system.web.dto.Views;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class AuctionController {
    private final AuctionService auctions;
    private final BidService bids;
    private final com.auction.system.service.PresenceService presence;

    @GetMapping("/api/auctions")
    public Views.PageView<Views.AuctionView> search(@RequestParam(required = false) String q,
                                                    @RequestParam(required = false) String category,
                                                    @RequestParam(required = false) String status,
                                                    @RequestParam(required = false) BigDecimal minPrice,
                                                    @RequestParam(required = false) BigDecimal maxPrice,
                                                    @RequestParam(required = false) Integer endingWithinHours,
                                                    @RequestParam(required = false) String condition,
                                                    @RequestParam(required = false) UUID sellerId,
                                                    @RequestParam(defaultValue = "ending") String sort,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "24") int size) {
        return auctions.search(new AuctionService.SearchParams(q, category, status, minPrice, maxPrice, endingWithinHours,
                condition, sellerId, sort, page, size, null), viewer());
    }

    @GetMapping("/api/categories")
    public List<Views.CategoryView> categories() { return auctions.categories(); }

    @GetMapping("/api/auctions/{id}")
    public Views.AuctionView get(@PathVariable UUID id) { return auctions.get(id, viewer()); }

    @GetMapping("/api/auctions/{id}/replay")
    public Views.ReplayView replay(@PathVariable UUID id) {
        return new Views.ReplayView(auctions.peek(id, viewer()), bids.replay(id, viewer()));
    }

    @GetMapping("/api/auctions/{id}/presence")
    public java.util.Map<String, Long> presence(@PathVariable UUID id) { return java.util.Map.of("count", presence.count(id)); }

    @GetMapping("/api/auctions/{id}/bids")
    public List<Views.BidView> history(@PathVariable UUID id, @RequestParam(defaultValue = "50") int limit) {
        return bids.history(id, viewer(), limit);
    }

    @PostMapping("/api/auctions")
    public Views.AuctionView create(@Valid @RequestBody Requests.CreateAuction r) { return auctions.create(CurrentUser.require(), r); }

    @PutMapping("/api/auctions/{id}")
    public Views.AuctionView update(@PathVariable UUID id, @Valid @RequestBody Requests.UpdateAuction r) {
        return auctions.update(CurrentUser.require(), id, r);
    }

    @DeleteMapping("/api/auctions/{id}")
    public Views.AuctionView cancel(@PathVariable UUID id) { return auctions.cancel(CurrentUser.require(), id); }

    @PostMapping("/api/auctions/{id}/bids")
    public Views.BidResult bid(@PathVariable UUID id, @Valid @RequestBody Requests.PlaceBid r) {
        return bids.placeBid(CurrentUser.require(), id, r.amount(), r.maxAmount(), r.maxAmount() != null ? BidKind.AUTO : BidKind.MANUAL);
    }

    @PostMapping("/api/auctions/{id}/buy-now")
    public Views.BidResult buyNow(@PathVariable UUID id) { return bids.buyNow(CurrentUser.require(), id); }

    @PostMapping("/api/auctions/{id}/watch")
    public Views.AuctionView watch(@PathVariable UUID id) { return auctions.toggleWatch(CurrentUser.require(), id, true); }

    @DeleteMapping("/api/auctions/{id}/watch")
    public Views.AuctionView unwatch(@PathVariable UUID id) { return auctions.toggleWatch(CurrentUser.require(), id, false); }

    private static AuthUser viewer() { return CurrentUser.get().orElse(null); }
}
