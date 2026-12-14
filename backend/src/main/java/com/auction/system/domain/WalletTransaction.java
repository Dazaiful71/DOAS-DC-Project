package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "wallet_transactions")
@Getter @Setter @NoArgsConstructor
public class WalletTransaction {
    @Id private UUID id;
    private UUID userId;
    @Enumerated(EnumType.STRING) private WalletTxType type;
    private BigDecimal amount;
    private BigDecimal balanceAfter;
    private String reference;
    private Instant createdAt;

    @PrePersist void prePersist() {
        if (id == null) id = UUID.randomUUID();
        createdAt = Instant.now();
    }
}
