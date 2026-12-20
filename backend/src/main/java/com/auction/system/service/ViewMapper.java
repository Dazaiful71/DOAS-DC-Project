package com.auction.system.service;

import com.auction.system.domain.Auction;
import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.Bid;
import com.auction.system.domain.User;
import com.auction.system.repo.BidRepository;
import com.auction.system.repo.UserRepository;
import com.auction.system.repo.WatchRepository;
import com.auction.system.security.AuthUser;
import com.auction.system.web.dto.Views;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Builds API views in batches (no N+1 queries) and hides what a viewer must not see. */
@Component
@RequiredArgsConstructor
public class ViewMapper {
    private final UserRepository users;
    private final WatchRepository watches;
    private final BidRepository bids;

    public static String mask(String username) {
        if (username == null || username.length() < 3) return "b***r";
        return username.charAt(0) + "***" + username.charAt(username.length() - 1);
    }

    public Map<UUID, User> usersById(Collection<UUID> ids) {
        Set<UUID> clean = ids.stream().filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        if (clean.isEmpty()) return Map.of();
        return users.findAllById(clean).stream().collect(Collectors.toMap(User::getId, Function.identity()));
    }

    public Views.UserSummary summary(User u) {
        if (u == null) return null;
        return new Views.UserSummary(u.getId(), u.getUsername(), u.name(), u.getAvatarUrl(), u.getRatingAvg(),
                u.getRatingCount(), u.getCreatedAt());
    }

    public Views.AuctionView auction(Auction a, AuthUser viewer) {
        return auctions(List.of(a), viewer).get(0);
    }

    public List<Views.AuctionView> auctions(List<Auction> list, AuthUser viewer) {
        Set<UUID> ids = new HashSet<>();
        list.forEach(a -> { ids.add(a.getSellerId()); ids.add(a.getLeaderId()); ids.add(a.getWinnerId()); });
        Map<UUID, User> byId = usersById(ids);
        Set<UUID> watched = new HashSet<>();
        Set<UUID> bidOn = new HashSet<>();
        if (viewer != null && !list.isEmpty()) {
            watches.findByUserIdOrderByCreatedAtDesc(viewer.id()).forEach(w -> watched.add(w.getAuctionId()));
            bidOn.addAll(bids.auctionIdsBidOnBy(viewer.id()));
        }
        return list.stream().map(a -> build(a, byId, viewer, watched, bidOn)).toList();
    }

    private Views.AuctionView build(Auction a, Map<UUID, User> byId, AuthUser viewer, Set<UUID> watched, Set<UUID> bidOn) {
        boolean isViewerLeader = viewer != null && viewer.id().equals(a.getLeaderId());
        boolean isSellerOrAdmin = viewer != null && (viewer.id().equals(a.getSellerId()) || viewer.isAdmin());
        User leader = byId.get(a.getLeaderId());
        User winner = byId.get(a.getWinnerId());
        String leaderName = leader == null ? null : isViewerLeader ? "You" : mask(leader.getUsername());
        boolean active = a.getStatus() == AuctionStatus.ACTIVE;
        boolean buyNowOpen = active && a.getBuyNowPrice() != null && a.getCurrentPrice().compareTo(a.getBuyNowPrice()) < 0;
        BidEngine.State st = new BidEngine.State(a.getStartingPrice(), a.getCurrentPrice(), a.getBidCount(),
                a.getLeaderId(), a.getLeaderMax(), a.getMinIncrement());
        String myStatus = null;
        if (viewer != null && bidOn.contains(a.getId())) {
            if (active) myStatus = isViewerLeader ? "LEADING" : "OUTBID";
            else myStatus = viewer.id().equals(a.getWinnerId()) ? "WON" : "LOST";
        }
        return new Views.AuctionView(a.getId(), a.getTitle(), a.getDescription(), a.getCategory().name(),
                a.getCategory().label(), a.getCondition().name(), a.getImageUrls(), a.getTags(),
                a.getStartingPrice(), a.getCurrentPrice(), active ? BidEngine.minNextBid(st) : null,
                buyNowOpen ? a.getBuyNowPrice() : null, a.getReservePrice() != null, a.reserveMet(),
                a.getBidCount(), a.getLeaderId(), leaderName, a.getWatchCount(), a.getViewCount(),
                a.getStartTime(), a.getEndTime(), a.getExtensionCount(), a.getStatus().name(),
                isSellerOrAdmin ? a.getModerationNote() : null, summary(byId.get(a.getSellerId())),
                a.getWinnerId(), winner == null ? null : (viewer != null && viewer.id().equals(winner.getId()) ? "You" : mask(winner.getUsername())),
                a.getFinalPrice(), a.getCreatedAt(), viewer == null ? null : watched.contains(a.getId()),
                isViewerLeader ? a.getLeaderMax() : null, myStatus);
    }

    public List<Views.BidView> bids(List<Bid> list, AuthUser viewer) {
        Map<UUID, User> byId = usersById(list.stream().map(Bid::getBidderId).toList());
        return list.stream().map(b -> {
            User u = byId.get(b.getBidderId());
            String name = viewer != null && viewer.id().equals(b.getBidderId()) ? "You"
                    : u == null ? "bidder" : mask(u.getUsername());
            return new Views.BidView(b.getId(), b.getBidderId(), name, b.getAmount(), b.getKind().name(),
                    b.getCreatedAt(), b.getLamport(), b.getNodeId(), b.getFenceToken());
        }).toList();
    }

    public Map<UUID, Views.UserSummary> summaries(Collection<UUID> ids) {
        Map<UUID, Views.UserSummary> out = new HashMap<>();
        usersById(ids).forEach((k, v) -> out.put(k, summary(v)));
        return out;
    }
}
