package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders")
@Getter @Setter @NoArgsConstructor
public class PurchaseOrder {
    @Id private UUID id;
    private UUID auctionId;
    private UUID buyerId;
    private UUID sellerId;
    private BigDecimal amount;
    private BigDecimal fee;
    @Enumerated(EnumType.STRING) private OrderStatus status;
    private String tracking;
    private String note;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant shippedAt;
    private Instant completedAt;

    @PrePersist void prePersist() {
        if (id == null) id = UUID.randomUUID();
        createdAt = updatedAt = Instant.now();
    }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }
}
