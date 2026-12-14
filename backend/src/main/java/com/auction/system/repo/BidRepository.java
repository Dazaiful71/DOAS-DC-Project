package com.auction.system.repo;

import com.auction.system.domain.Bid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface BidRepository extends JpaRepository<Bid, UUID> {
    List<Bid> findByAuctionIdOrderByCreatedAtDescAmountDesc(UUID auctionId, Pageable pageable);
    List<Bid> findByAuctionIdOrderByCreatedAtAsc(UUID auctionId);
    long countByAuctionId(UUID auctionId);
    long countByBidderId(UUID bidderId);
    long countByCreatedAtAfter(Instant since);

    @Query("select distinct b.auctionId from Bid b where b.bidderId = :bidderId")
    List<UUID> auctionIdsBidOnBy(@Param("bidderId") UUID bidderId);

    @Query("select count(distinct b.bidderId) from Bid b where b.auctionId = :auctionId")
    long distinctBidders(@Param("auctionId") UUID auctionId);

    /** Per bidder per seller: how many of that seller's auctions they bid on and how many they won. */
    @Query(value = """
            select b.bidder_id as bidder, a.seller_id as seller,
                   count(distinct a.id) as auctions,
                   count(distinct case when a.winner_id = b.bidder_id then a.id end) as wins,
                   count(*) as bids
            from bids b join auctions a on a.id = b.auction_id
            where b.kind <> 'BUY_NOW'
            group by b.bidder_id, a.seller_id
            having count(distinct a.id) >= 2""", nativeQuery = true)
    List<Object[]> bidderSellerStats();

    @Query(value = """
            select b.bidder_id, count(*) from bids b
            where b.created_at > :since group by b.bidder_id having count(*) >= :threshold""", nativeQuery = true)
    List<Object[]> burstBidders(@Param("since") Instant since, @Param("threshold") long threshold);
}
