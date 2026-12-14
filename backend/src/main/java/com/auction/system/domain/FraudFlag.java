package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "fraud_flags")
@Getter @Setter @NoArgsConstructor
public class FraudFlag {
    @Id private UUID id;
    private UUID auctionId;
    private UUID userId;
    private UUID sellerId;
    private String kind;
    private int score;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") private List<String> reasons = new ArrayList<>();
    @Enumerated(EnumType.STRING) private FlagStatus status = FlagStatus.OPEN;
    private String aiExplanation;
    private Instant createdAt;
    private Instant updatedAt;

    @PrePersist void prePersist() {
        if (id == null) id = UUID.randomUUID();
        createdAt = updatedAt = Instant.now();
    }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }
}
