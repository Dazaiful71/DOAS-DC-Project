package com.auction.system.repo;

import com.auction.system.domain.AgentLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AgentLogRepository extends JpaRepository<AgentLog, Long> {
    List<AgentLog> findByAgentIdOrderByIdDesc(UUID agentId, Pageable pageable);
}
