package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "cluster_events")
@Getter @Setter @NoArgsConstructor
public class ClusterEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private String type;
    private int nodeId;
    private long epoch;
    private long lamport;
    private String detail;
    private Instant createdAt = Instant.now();
}
