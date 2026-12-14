package com.auction.system.repo;

import com.auction.system.domain.ClusterEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ClusterEventRepository extends JpaRepository<ClusterEvent, Long> {
    List<ClusterEvent> findAllByOrderByIdDesc(Pageable pageable);
    List<ClusterEvent> findByTypeOrderByIdDesc(String type, Pageable pageable);
}
