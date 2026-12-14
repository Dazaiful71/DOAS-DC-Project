package com.auction.system.repo;

import com.auction.system.domain.AgentStatus;
import com.auction.system.domain.BidAgent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BidAgentRepository extends JpaRepository<BidAgent, UUID> {
    List<BidAgent> findByStatus(AgentStatus status);
    List<BidAgent> findByUserIdOrderByCreatedAtDesc(UUID userId);
    Optional<BidAgent> findByUserIdAndAuctionId(UUID userId, UUID auctionId);
    List<BidAgent> findByAuctionId(UUID auctionId);
}
