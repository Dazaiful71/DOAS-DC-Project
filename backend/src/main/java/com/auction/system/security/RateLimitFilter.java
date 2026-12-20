package com.auction.system.security;

import com.auction.system.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

/**
 * Fixed-window rate limiter shared by every node through Redis, so a client cannot
 * dodge the limit by being load-balanced across servers. Bids and auth get tighter limits.
 */
@Component
@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {
    private final StringRedisTemplate redis;
    private final AppProperties props;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String p = request.getRequestURI();
        return !p.startsWith("/api/") || p.startsWith("/api/files/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getRequestURI();
        String bucket;
        int limit;
        if (path.endsWith("/bids") && "POST".equals(req.getMethod())) {
            bucket = "bid"; limit = props.security().bidRateLimitPerMinute();
        } else if (path.startsWith("/api/auth/")) {
            bucket = "auth"; limit = props.security().authRateLimitPerMinute();
        } else if (path.startsWith("/api/ai/")) {
            bucket = "ai"; limit = 30;
        } else {
            bucket = "api"; limit = props.security().rateLimitPerMinute();
        }
        String who = CurrentUser.get().map(u -> "u:" + u.id()).orElse("ip:" + ClientIp.of(req));
        long window = System.currentTimeMillis() / 60_000;
        String key = "rl:" + bucket + ":" + who + ":" + window;
        Long count;
        try {
            count = redis.opsForValue().increment(key);
            if (count != null && count == 1) redis.expire(key, Duration.ofSeconds(70));
        } catch (Exception e) {
            count = 0L; // fail open if Redis is briefly unavailable
        }
        res.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        if (count != null && count > limit) {
            res.setStatus(429);
            res.setContentType("application/json");
            res.setHeader("Retry-After", "60");
            res.getWriter().write("{\"status\":429,\"code\":\"RATE_LIMITED\",\"message\":\"Too many requests, slow down a little\"}");
            return;
        }
        chain.doFilter(req, res);
    }
}
