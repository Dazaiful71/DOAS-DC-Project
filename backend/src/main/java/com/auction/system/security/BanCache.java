package com.auction.system.security;

import com.auction.system.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Short-lived cache so a ban takes effect within seconds without a DB hit per request. */
@Component
@RequiredArgsConstructor
public class BanCache {
    private final UserRepository users;
    private final Map<UUID, long[]> cache = new ConcurrentHashMap<>();

    public boolean isBanned(UUID id) {
        long now = System.currentTimeMillis();
        long[] entry = cache.get(id);
        if (entry != null && now - entry[1] < 15_000) return entry[0] == 1;
        boolean banned = users.findById(id).map(u -> u.isBanned()).orElse(true);
        cache.put(id, new long[]{banned ? 1 : 0, now});
        return banned;
    }

    public void evict(UUID id) { cache.remove(id); }
}
