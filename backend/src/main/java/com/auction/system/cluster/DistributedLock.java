package com.auction.system.cluster;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Redis mutex with an owner token (only the holder can release it) and a fencing token
 * (monotonic number from INCR). Writers store the fence on the row and refuse to write with an
 * older one, so a holder whose lock expired mid-operation cannot clobber newer data.
 */
@Component
public class DistributedLock {
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
              return redis.call('DEL', KEYS[1])
            end
            return 0""", Long.class);

    private final StringRedisTemplate redis;
    private final ClusterMetrics metrics;

    public DistributedLock(StringRedisTemplate redis, ClusterMetrics metrics) {
        this.redis = redis;
        this.metrics = metrics;
    }

    public record Lease(String key, String owner, long fence) {}

    public Optional<Lease> tryAcquire(String name, long ttlMs, long waitMs) {
        String key = "doas:lock:" + name;
        String owner = UUID.randomUUID().toString();
        long deadline = System.currentTimeMillis() + waitMs;
        long backoff = 5;
        long started = System.nanoTime();
        while (true) {
            Boolean ok = redis.opsForValue().setIfAbsent(key, owner, Duration.ofMillis(ttlMs));
            if (Boolean.TRUE.equals(ok)) {
                Long fence = redis.opsForValue().increment("doas:fence:" + name);
                metrics.lockWait(true, System.nanoTime() - started);
                return Optional.of(new Lease(key, owner, fence == null ? 0 : fence));
            }
            if (System.currentTimeMillis() >= deadline) {
                metrics.lockWait(false, System.nanoTime() - started);
                return Optional.empty();
            }
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
            backoff = Math.min(backoff * 2, 50);
        }
    }

    public void release(Lease lease) {
        try {
            redis.execute(RELEASE, List.of(lease.key()), lease.owner());
        } catch (Exception ignored) {
            // lock expires on its own
        }
    }
}
