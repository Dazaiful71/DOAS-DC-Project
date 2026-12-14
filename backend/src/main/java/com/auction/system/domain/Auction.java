package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "auctions")
@Getter @Setter @NoArgsConstructor
public class Auction {
    @Id private UUID id;
    private UUID sellerId;
    private String title;
    private String description;
    @Enumerated(EnumType.STRING) private Category category;
    @Enumerated(EnumType.STRING) @Column(name = "item_condition") private ItemCondition condition;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") private List<String> imageUrls = new ArrayList<>();
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") private List<String> tags = new ArrayList<>();
    private BigDecimal startingPrice;
    private BigDecimal currentPrice;
    private BigDecimal reservePrice;
    private BigDecimal buyNowPrice;
    private BigDecimal minIncrement;
    private int bidCount;
    private UUID leaderId;
    /** Highest proxy maximum of the current leader. Never exposed to other users. */
    private BigDecimal leaderMax;
    private int watchCount;
    private int viewCount;
    private Instant startTime;
    private Instant endTime;
    private Instant originalEndTime;
    private int extensionCount;
    @Enumerated(EnumType.STRING) private AuctionStatus status;
    private String moderationNote;
    private UUID winnerId;
    private BigDecimal finalPrice;
    /** Fencing token of the last lock holder that wrote this row (monotonic, from Redis INCR). */
    private long fenceToken;
    @Version private long version;
    private Instant createdAt;
    private Instant updatedAt;

    @PrePersist void prePersist() {
        if (id == null) id = UUID.randomUUID();
        createdAt = updatedAt = Instant.now();
    }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }

    public boolean isActive() { return status == AuctionStatus.ACTIVE; }
    public boolean reserveMet() { return reservePrice == null || (bidCount > 0 && currentPrice.compareTo(reservePrice) >= 0); }
}
