package com.auction.system.repo;

import com.auction.system.domain.Auction;
import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.Category;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuctionRepository extends JpaRepository<Auction, UUID>, JpaSpecificationExecutor<Auction> {

    /** Row lock: the database-level guarantee that bids on one auction are applied one at a time, on any node. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Auction a where a.id = :id")
    Optional<Auction> lockById(@Param("id") UUID id);

    List<Auction> findByStatusAndEndTimeBefore(AuctionStatus status, Instant time);

    Page<Auction> findBySellerIdOrderByCreatedAtDesc(UUID sellerId, Pageable pageable);

    List<Auction> findBySellerId(UUID sellerId);

    List<Auction> findByWinnerIdOrderByEndTimeDesc(UUID winnerId);

    Page<Auction> findByStatusOrderByCreatedAtAsc(AuctionStatus status, Pageable pageable);

    long countByStatus(AuctionStatus status);

    @Query("select coalesce(sum(a.leaderMax), 0) from Auction a where a.status = com.auction.system.domain.AuctionStatus.ACTIVE and a.leaderId = :userId and a.id <> :exclude")
    BigDecimal exposureExcluding(@Param("userId") UUID userId, @Param("exclude") UUID exclude);

    @Query("select coalesce(sum(a.leaderMax), 0) from Auction a where a.status = com.auction.system.domain.AuctionStatus.ACTIVE and a.leaderId = :userId")
    BigDecimal exposure(@Param("userId") UUID userId);

    @Query("select a from Auction a where a.status = com.auction.system.domain.AuctionStatus.SOLD and a.category = :category and a.id <> :exclude order by a.endTime desc")
    List<Auction> soldInCategory(@Param("category") Category category, @Param("exclude") UUID exclude, Pageable pageable);

    @Query(value = """
            select * from auctions
            where status = 'SOLD' and id <> :exclude
              and search_vector @@ to_tsquery('english', :q)
            order by ts_rank(search_vector, to_tsquery('english', :q)) desc, end_time desc
            limit 20""", nativeQuery = true)
    /** Sold lots matching any of the terms; pass a query built by {@code AiService.anyOf}. */
    List<Auction> soldSimilar(@Param("q") String q, @Param("exclude") UUID exclude);

    @Query(value = "select id from auctions where search_vector @@ websearch_to_tsquery('english', :q)", nativeQuery = true)
    List<UUID> fullTextIds(@Param("q") String q);

    @Query("select a from Auction a where a.status = com.auction.system.domain.AuctionStatus.ACTIVE and a.category in :cats and a.sellerId <> :userId order by a.endTime asc")
    List<Auction> activeInCategories(@Param("cats") Collection<Category> cats, @Param("userId") UUID userId, Pageable pageable);

    @Modifying
    @Query("update Auction a set a.viewCount = a.viewCount + 1 where a.id = :id")
    void incrementViews(@Param("id") UUID id);

    @Query("select coalesce(sum(a.finalPrice), 0) from Auction a where a.status = com.auction.system.domain.AuctionStatus.SOLD")
    BigDecimal grossMerchandiseValue();

    @Query("select a.category, count(a) from Auction a where a.status = com.auction.system.domain.AuctionStatus.ACTIVE group by a.category")
    List<Object[]> activeCountByCategory();
}
