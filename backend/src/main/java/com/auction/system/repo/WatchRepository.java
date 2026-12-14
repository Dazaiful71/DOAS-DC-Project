package com.auction.system.repo;

import com.auction.system.domain.Watch;
import com.auction.system.domain.WatchId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WatchRepository extends JpaRepository<Watch, WatchId> {
    List<Watch> findByUserIdOrderByCreatedAtDesc(UUID userId);
    List<Watch> findByAuctionId(UUID auctionId);
    boolean existsByUserIdAndAuctionId(UUID userId, UUID auctionId);
}
