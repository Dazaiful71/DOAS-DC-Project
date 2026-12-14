package com.auction.system.domain;

import java.io.Serializable;
import java.util.UUID;

public record WatchId(UUID userId, UUID auctionId) implements Serializable {
    public WatchId() { this(null, null); }
}
