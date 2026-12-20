package com.auction.system.service;

import com.auction.system.cluster.EventBus;
import com.auction.system.cluster.NodeState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;
import org.springframework.web.socket.messaging.SessionUnsubscribeEvent;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "N people here now" on an auction, counted across the whole cluster.
 *
 * Each node tracks which of its own WebSocket sessions watch which auction, and keeps one entry per
 * session in a Redis sorted set per auction, scored by last-seen time. Entries are refreshed every
 * 20 seconds, so a node that crashes stops being counted within a minute without any cleanup step.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PresenceService {
    private static final Pattern AUCTION_TOPIC = Pattern.compile("^/topic/auctions/([0-9a-f-]{36})$");
    private static final long STALE_MS = 60_000;

    private final StringRedisTemplate redis;
    private final EventBus bus;
    private final NodeState node;

    /** session id -> (subscription id -> auction id), for this node's sessions only. */
    private final Map<String, Map<String, UUID>> local = new ConcurrentHashMap<>();

    private static String key(UUID auctionId) { return "doas:presence:" + auctionId; }
    private String member(String session) { return node.id() + ":" + session; }

    @EventListener
    public void onSubscribe(SessionSubscribeEvent e) {
        StompHeaderAccessor acc = StompHeaderAccessor.wrap(e.getMessage());
        String dest = acc.getDestination();
        if (dest == null || acc.getSessionId() == null) return;
        Matcher m = AUCTION_TOPIC.matcher(dest);
        if (!m.matches()) return;
        UUID auctionId = UUID.fromString(m.group(1));
        local.computeIfAbsent(acc.getSessionId(), k -> new ConcurrentHashMap<>()).put(String.valueOf(acc.getSubscriptionId()), auctionId);
        touch(auctionId, acc.getSessionId());
        broadcast(auctionId);
    }

    @EventListener
    public void onUnsubscribe(SessionUnsubscribeEvent e) {
        StompHeaderAccessor acc = StompHeaderAccessor.wrap(e.getMessage());
        Map<String, UUID> subs = local.get(acc.getSessionId());
        if (subs == null) return;
        UUID auctionId = subs.remove(String.valueOf(acc.getSubscriptionId()));
        if (auctionId != null && !subs.containsValue(auctionId)) leave(auctionId, acc.getSessionId());
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent e) {
        Map<String, UUID> subs = local.remove(e.getSessionId());
        if (subs != null) Set.copyOf(subs.values()).forEach(a -> leave(a, e.getSessionId()));
    }

    public long count(UUID auctionId) {
        try {
            redis.opsForZSet().removeRangeByScore(key(auctionId), 0, System.currentTimeMillis() - STALE_MS);
            Long n = redis.opsForZSet().zCard(key(auctionId));
            return n == null ? 0 : n;
        } catch (Exception ex) {
            return 0;
        }
    }

    @Scheduled(fixedDelay = 20_000, initialDelay = 20_000)
    public void heartbeat() {
        local.forEach((session, subs) -> Set.copyOf(subs.values()).forEach(a -> touch(a, session)));
    }

    private void touch(UUID auctionId, String session) {
        try {
            redis.opsForZSet().add(key(auctionId), member(session), System.currentTimeMillis());
            redis.expire(key(auctionId), java.time.Duration.ofMinutes(5));
        } catch (Exception ex) {
            log.debug("presence update failed: {}", ex.getMessage());
        }
    }

    private void leave(UUID auctionId, String session) {
        try {
            redis.opsForZSet().remove(key(auctionId), member(session));
        } catch (Exception ignored) {
        }
        broadcast(auctionId);
    }

    private void broadcast(UUID auctionId) {
        bus.publish("presence", "/topic/auctions/" + auctionId + "/presence", Map.of("count", count(auctionId)));
    }
}
