package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ratings")
@Getter @Setter @NoArgsConstructor
public class Rating {
    @Id private UUID id;
    private UUID orderId;
    private UUID raterId;
    private UUID rateeId;
    private int stars;
    private String comment;
    private Instant createdAt;

    @PrePersist void prePersist() {
        if (id == null) id = UUID.randomUUID();
        createdAt = Instant.now();
    }
}
