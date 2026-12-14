package com.auction.system.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Node node, Cluster cluster, Security security, Auction auction, Uploads uploads, Ai ai) {

    public record Node(int id, String host, int rmiPort, String peers) {
        /** Parses "2@host:1102,3@host:1103". */
        public List<Peer> peerList() {
            List<Peer> out = new ArrayList<>();
            if (peers == null || peers.isBlank()) return out;
            for (String raw : peers.split(",")) {
                String p = raw.trim();
                if (p.isEmpty()) continue;
                String[] idAndAddr = p.split("@");
                String[] hostPort = idAndAddr[1].split(":");
                out.add(new Peer(Integer.parseInt(idAndAddr[0]), hostPort[0], Integer.parseInt(hostPort[1])));
            }
            return out;
        }
    }

    public record Peer(int id, String host, int port) {}

    public record Cluster(long heartbeatMs, int heartbeatMisses, long electionTimeoutMs, long leaderLeaseMs,
                          long clockSyncMs, long settlementMs, long twoPcTimeoutMs) {}

    public record Security(String jwtSecret, int jwtTtlHours, String corsOrigins, int rateLimitPerMinute,
                           int bidRateLimitPerMinute) {
        public List<String> corsOriginList() {
            return Arrays.stream(corsOrigins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        }
    }

    public record Auction(int antiSnipeWindowSeconds, int antiSnipeExtensionSeconds, int antiSnipeMaxExtensions,
                          BigDecimal platformFeePercent,
                          BigDecimal welcomeCredit, boolean seedDemoData) {}

    public record Uploads(String dir) {}

    public record Ai(String googleApiKey, String geminiModel, String geminiFastModel,
                     long agentIntervalMs) {}
}
