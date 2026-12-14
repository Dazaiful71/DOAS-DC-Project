package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "bids")
@Getter @Setter @NoArgsConstructor
public class Bid {
    @Id private UUID id;
    private UUID auctionId;
    private UUID bidderId;
    private BigDecimal amount;
    @Enumerated(EnumType.STRING) private BidKind kind;
    private long lamport;
    private int nodeId;
    private long fenceToken;
    private Instant createdAt;

    @PrePersist void prePersist() {
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = Instant.now();
    }
}
