package com.auction.system.service;

import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.FlagStatus;
import com.auction.system.domain.OrderStatus;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.BidRepository;
import com.auction.system.repo.FraudFlagRepository;
import com.auction.system.repo.OrderRepository;
import com.auction.system.repo.TxLogRepository;
import com.auction.system.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class StatsService {
    private final AuctionRepository auctions;
    private final BidRepository bids;
    private final UserRepository users;
    private final OrderRepository orders;
    private final FraudFlagRepository flags;
    private final TxLogRepository txLog;

    public Map<String, Object> publicStats() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("liveAuctions", auctions.countByStatus(AuctionStatus.ACTIVE));
        m.put("itemsSold", auctions.countByStatus(AuctionStatus.SOLD));
        m.put("totalBids", bids.count());
        m.put("bidsLastHour", bids.countByCreatedAtAfter(Instant.now().minus(Duration.ofHours(1))));
        m.put("members", users.count());
        m.put("gmv", auctions.grossMerchandiseValue());
        return m;
    }

    public Map<String, Object> adminStats() {
        Map<String, Object> m = publicStats();
        m.put("pendingReview", auctions.countByStatus(AuctionStatus.PENDING_REVIEW));
        m.put("unsold", auctions.countByStatus(AuctionStatus.UNSOLD));
        m.put("ordersInEscrow", orders.countByStatus(OrderStatus.PAID) + orders.countByStatus(OrderStatus.SHIPPED));
        m.put("openDisputes", orders.countByStatus(OrderStatus.DISPUTED));
        m.put("openFraudFlags", flags.countByStatus(FlagStatus.OPEN));
        m.put("twoPcCommitted", txLog.countByState("COMMITTED"));
        m.put("twoPcAborted", txLog.countByState("ABORTED"));
        m.put("bidsLast24h", bids.countByCreatedAtAfter(Instant.now().minus(Duration.ofHours(24))));
        return m;
    }
}
