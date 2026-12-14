package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "agent_log")
@Getter @Setter @NoArgsConstructor
public class AgentLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private UUID agentId;
    private String action;
    private BigDecimal amount;
    private String reasoning;
    private String provider;
    private Instant createdAt = Instant.now();
}
