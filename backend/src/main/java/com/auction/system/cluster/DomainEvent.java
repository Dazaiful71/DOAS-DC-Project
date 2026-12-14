package com.auction.system.cluster;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Message on the cluster event bus. destination is a STOMP destination such as
 * /topic/auctions/{id}; when userId is set it is delivered to that user's private queue instead.
 */
public record DomainEvent(String kind, String destination, String userId, JsonNode payload, int originNode, long lamport) {}
