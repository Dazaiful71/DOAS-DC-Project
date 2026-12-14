package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users")
@Getter @Setter @NoArgsConstructor
public class User {
    @Id private UUID id;
    private String username;
    private String email;
    private String passwordHash;
    @Enumerated(EnumType.STRING) private Role role = Role.USER;
    private String displayName;
    private String avatarUrl;
    private String bio;
    private String location;
    private BigDecimal balance = BigDecimal.ZERO;
    private BigDecimal ratingAvg = BigDecimal.ZERO;
    private int ratingCount;
    private boolean banned;
    private String registerIp;
    private String lastLoginIp;
    private Instant createdAt;
    private Instant updatedAt;

    @PrePersist void prePersist() {
        if (id == null) id = UUID.randomUUID();
        createdAt = updatedAt = Instant.now();
    }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }

    public boolean isAdmin() { return role == Role.ADMIN; }
    public String name() { return displayName != null && !displayName.isBlank() ? displayName : username; }
}
