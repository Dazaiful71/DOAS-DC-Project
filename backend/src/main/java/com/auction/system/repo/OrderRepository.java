package com.auction.system.repo;

import com.auction.system.domain.OrderStatus;
import com.auction.system.domain.PurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<PurchaseOrder, UUID> {
    Optional<PurchaseOrder> findByAuctionId(UUID auctionId);
    List<PurchaseOrder> findByBuyerIdOrderByCreatedAtDesc(UUID buyerId);
    List<PurchaseOrder> findBySellerIdOrderByCreatedAtDesc(UUID sellerId);
    List<PurchaseOrder> findByStatusOrderByUpdatedAtDesc(OrderStatus status);
    long countByStatus(OrderStatus status);
}
