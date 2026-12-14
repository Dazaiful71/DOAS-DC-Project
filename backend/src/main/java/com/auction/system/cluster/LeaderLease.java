package com.auction.system.cluster;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Leader lease + fencing in Redis. An elected leader may only run coordinator-only work
 * (settlement, AI agents, clock sync) while it holds "doas:leader" = "<id>:<epoch>".
 * A partitioned old leader loses the lease when it expires, so two nodes can never settle at once.
 */
@Component
public class LeaderLease {
    private static final String KEY = "doas:leader";
    private static final String EPOCH_KEY = "doas:epoch";

    private static final DefaultRedisScript<Long> RENEW = new DefaultRedisScript<>("""
            local v = redis.call('GET', KEYS[1])
            if (not v) or v == ARGV[1] then
              redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
              return 1
            end
            return 0""", Long.class);

    private final StringRedisTemplate redis;

    public LeaderLease(StringRedisTemplate redis) { this.redis = redis; }

    /** Globally monotonic election epoch. */
    public long nextEpoch() {
        Long e = redis.opsForValue().increment(EPOCH_KEY);
        return e == null ? System.currentTimeMillis() : e;
    }

    public void claim(int nodeId, long epoch, long ttlMs) {
        redis.opsForValue().set(KEY, nodeId + ":" + epoch, Duration.ofMillis(ttlMs));
    }

    public boolean renew(int nodeId, long epoch, long ttlMs) {
        Long r = redis.execute(RENEW, List.of(KEY), nodeId + ":" + epoch, String.valueOf(ttlMs));
        return r != null && r == 1L;
    }

    public boolean holds(int nodeId, long epoch) {
        try {
            return (nodeId + ":" + epoch).equals(redis.opsForValue().get(KEY));
        } catch (Exception e) {
            return false;
        }
    }

    public String current() {
        try { return redis.opsForValue().get(KEY); } catch (Exception e) { return null; }
    }
}
