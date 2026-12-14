package com.auction.system.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The caller's address, as decided by the nginx edge. nginx accepts forwarded-for headers only from
 * trusted proxies and passes the result in X-Real-IP, overwriting anything the client sent. The nodes
 * are not reachable except through nginx, so X-Forwarded-For (which a client can write) is never read.
 */
public final class ClientIp {
    private ClientIp() {}

    public static String of(HttpServletRequest req) {
        String real = req.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) return real.trim();
        return req.getRemoteAddr();
    }
}
