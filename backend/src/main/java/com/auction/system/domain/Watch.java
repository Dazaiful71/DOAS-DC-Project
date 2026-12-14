package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "watchlist")
@IdClass(WatchId.class)
@Getter @Setter @NoArgsConstructor
public class Watch {
    @Id private UUID userId;
    @Id private UUID auctionId;
    private Instant createdAt = Instant.now();

    public Watch(UUID userId, UUID auctionId) { this.userId = userId; this.auctionId = auctionId; }
}
