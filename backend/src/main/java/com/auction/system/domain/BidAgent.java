package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "bid_agents")
@Getter @Setter @NoArgsConstructor
public class BidAgent {
    @Id private UUID id;
    private UUID userId;
    private UUID auctionId;
    private BigDecimal maxBudget;
    private String strategy;
    @Enumerated(EnumType.STRING) private AgentStatus status;
    private Instant lastActionAt;
    private Instant createdAt;

    @PrePersist void prePersist() {
        if (id == null) id = UUID.randomUUID();
        createdAt = Instant.now();
    }
}
