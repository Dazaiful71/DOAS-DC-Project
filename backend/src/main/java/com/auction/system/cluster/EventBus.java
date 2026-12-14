package com.auction.system.cluster;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Cross-node event relay. Every node publishes domain events to one Redis channel and every node
 * (including the publisher) relays them to its own WebSocket clients. A browser connected to node 1
 * therefore sees a bid placed through node 3 instantly. Receiving an event also advances the Lamport clock.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventBus implements MessageListener {
    public static final String CHANNEL = "doas:events";

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final SimpMessagingTemplate ws;
    private final LamportClock lamport;
    private final NodeState node;

    public void publish(String kind, String destination, Object payload) {
        send(new DomainEvent(kind, destination, null, mapper.valueToTree(payload), node.id(), lamport.tick()));
    }

    public void publishToUser(UUID userId, String kind, Object payload) {
        send(new DomainEvent(kind, "/queue/notifications", userId.toString(), mapper.valueToTree(payload), node.id(), lamport.tick()));
    }

    private void send(DomainEvent e) {
        try {
            redis.convertAndSend(CHANNEL, mapper.writeValueAsString(e));
        } catch (Exception ex) {
            log.warn("Event bus publish failed, delivering locally only: {}", ex.getMessage());
            deliver(e);
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            DomainEvent e = mapper.readValue(new String(message.getBody(), StandardCharsets.UTF_8), DomainEvent.class);
            lamport.onReceive(e.lamport());
            deliver(e);
        } catch (Exception ex) {
            log.warn("Bad event on bus: {}", ex.getMessage());
        }
    }

    private void deliver(DomainEvent e) {
        if (e.userId() != null) {
            ws.convertAndSendToUser(e.userId(), e.destination(), e);
        } else {
            ws.convertAndSend(e.destination(), e);
        }
    }

    @Configuration
    static class Wiring {
        @Bean
        RedisMessageListenerContainer eventBusContainer(RedisConnectionFactory cf, EventBus bus) {
            RedisMessageListenerContainer c = new RedisMessageListenerContainer();
            c.setConnectionFactory(cf);
            c.addMessageListener(bus, new ChannelTopic(CHANNEL));
            return c;
        }
    }
}
