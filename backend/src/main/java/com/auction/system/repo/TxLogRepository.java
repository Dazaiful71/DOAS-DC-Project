package com.auction.system.repo;

import com.auction.system.domain.TxLogEntry;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TxLogRepository extends JpaRepository<TxLogEntry, Long> {
    Optional<TxLogEntry> findByTxId(String txId);
    List<TxLogEntry> findAllByOrderByIdDesc(Pageable pageable);
    List<TxLogEntry> findByStateAndCreatedAtBefore(String state, Instant before);
    List<TxLogEntry> findByAuctionIdOrderByIdDesc(UUID auctionId);
    long countByState(String state);
}
