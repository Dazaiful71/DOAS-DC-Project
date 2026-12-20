package com.auction.system.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Response shapes. Entities never leave the API directly. */
public final class Views {
    private Views() {}

    public record UserSummary(UUID id, String username, String displayName, String avatarUrl,
                              BigDecimal ratingAvg, int ratingCount, Instant memberSince) {}

    public record Me(UUID id, String username, String email, String role, String displayName, String avatarUrl,
                     String bio, String location, BigDecimal balance, BigDecimal held, BigDecimal available,
                     BigDecimal ratingAvg, int ratingCount, Instant createdAt) {}

    public record AuthResponse(String token, Me user) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AuctionView(UUID id, String title, String description, String category, String categoryLabel,
                              String condition, List<String> imageUrls, List<String> tags,
                              BigDecimal startingPrice, BigDecimal currentPrice, BigDecimal minNextBid,
                              BigDecimal buyNowPrice, boolean hasReserve, boolean reserveMet,
                              int bidCount, UUID leaderId, String leaderName, int watchCount, int viewCount,
                              Instant startTime, Instant endTime, int extensionCount, String status,
                              String moderationNote, UserSummary seller, UUID winnerId, String winnerName,
                              BigDecimal finalPrice, Instant createdAt, Boolean watching, BigDecimal myMaxBid,
                              String myStatus) {}

    public record BidView(UUID id, UUID bidderId, String bidderName, BigDecimal amount, String kind,
                          Instant createdAt, long lamport, int nodeId, long fenceToken) {}

    /** Everything needed to replay an auction bid by bid. */
    public record ReplayView(AuctionView auction, List<BidView> bids) {}

    public record BidResult(AuctionView auction, List<BidView> placed, boolean leading, boolean extended, String message) {}

    public record PageView<T>(List<T> items, int page, int size, long total, int totalPages) {}

    public record CategoryView(String key, String label, long activeCount) {}

    public record NotificationView(UUID id, String type, String title, String body, String link, boolean read, Instant createdAt) {}

    public record WalletView(BigDecimal balance, BigDecimal held, BigDecimal available, List<WalletTxView> transactions) {}

    public record WalletTxView(UUID id, String type, BigDecimal amount, BigDecimal balanceAfter, String reference, Instant createdAt) {}

    public record OrderView(UUID id, UUID auctionId, String auctionTitle, String imageUrl, UserSummary buyer, UserSummary seller,
                            BigDecimal amount, BigDecimal fee, String status, String tracking, String note,
                            Instant createdAt, Instant shippedAt, Instant completedAt, boolean iAmBuyer,
                            boolean canRate, Integer myRating) {}

    public record RatingView(UUID id, UserSummary rater, int stars, String comment, Instant createdAt) {}

    public record ProfileView(UserSummary user, String bio, String location, long itemsSold, long activeListings,
                              List<AuctionView> listings, List<RatingView> ratings) {}

    public record AgentView(UUID id, UUID auctionId, String auctionTitle, BigDecimal maxBudget, String strategy,
                            String status, Instant lastActionAt, Instant createdAt, List<AgentLogView> log) {}

    public record AgentLogView(String action, BigDecimal amount, String reasoning, String provider, Instant createdAt) {}

    public record FraudFlagView(UUID id, String kind, int score, List<String> reasons, String status, String aiExplanation,
                                UserSummary user, UserSummary seller, UUID auctionId, Instant updatedAt) {}

    public record AdminUserView(UUID id, String username, String email, String role, boolean banned, BigDecimal balance,
                                BigDecimal ratingAvg, int ratingCount, String registerIp, String lastLoginIp, Instant createdAt) {}

    public record StatsView(Map<String, Object> values) {}
}
