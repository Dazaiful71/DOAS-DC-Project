package com.auction.system.repo;

import com.auction.system.domain.Rating;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface RatingRepository extends JpaRepository<Rating, UUID> {
    boolean existsByOrderIdAndRaterId(UUID orderId, UUID raterId);
    List<Rating> findByRateeIdOrderByCreatedAtDesc(UUID rateeId);
    List<Rating> findByOrderId(UUID orderId);

    @Query("select avg(r.stars) from Rating r where r.rateeId = :id")
    Double average(@Param("id") UUID id);

    long countByRateeId(UUID rateeId);
}
