package com.auction.system.cluster;

import com.auction.system.domain.ClusterEvent;
import com.auction.system.repo.ClusterEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Durable audit trail of coordination events (elections, failovers, clock sync, 2PC) shown in the admin console. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClusterEvents {
    private final ClusterEventRepository repo;
    private final LamportClock lamport;
    private final NodeState node;
    private final ClusterMetrics metrics;
    @Lazy private final EventBus bus;

    public void record(String type, long epoch, String detail) {
        metrics.event(type);
        ClusterEvent e = new ClusterEvent();
        e.setType(type);
        e.setNodeId(node.id());
        e.setEpoch(epoch);
        e.setLamport(lamport.tick());
        e.setDetail(detail);
        try {
            repo.save(e);
            bus.publish("cluster", "/topic/cluster", Map.of(
                    "type", type, "nodeId", node.id(), "epoch", epoch,
                    "lamport", e.getLamport(), "detail", detail == null ? "" : detail,
                    "createdAt", e.getCreatedAt().toString()));
        } catch (Exception ex) {
            log.warn("Could not record cluster event {}: {}", type, ex.getMessage());
        }
        log.info("[cluster] {} epoch={} {}", type, epoch, detail);
    }
}
