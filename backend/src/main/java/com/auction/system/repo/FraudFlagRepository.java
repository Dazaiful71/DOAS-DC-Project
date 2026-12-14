package com.auction.system.repo;

import com.auction.system.domain.FlagStatus;
import com.auction.system.domain.FraudFlag;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FraudFlagRepository extends JpaRepository<FraudFlag, UUID> {
    Optional<FraudFlag> findByKindAndUserIdAndSellerId(String kind, UUID userId, UUID sellerId);
    List<FraudFlag> findByStatusOrderByScoreDesc(FlagStatus status);
    List<FraudFlag> findAllByOrderByUpdatedAtDesc();
    long countByStatus(FlagStatus status);
}
