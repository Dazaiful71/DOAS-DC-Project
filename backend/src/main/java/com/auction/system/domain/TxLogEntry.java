package com.auction.system.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "transaction_log")
@Getter @Setter @NoArgsConstructor
public class TxLogEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private String txId;
    private UUID auctionId;
    private int coordinatorId;
    private long epoch;
    /** PREPARING, COMMITTED, ABORTED */
    private String state;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") private List<Integer> participants = new ArrayList<>();
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") private Map<String, String> votes = new HashMap<>();
    private String detail;
    private Instant createdAt = Instant.now();
    private Instant decidedAt;
}
