package com.auction.system.config;

import com.auction.system.cluster.NodeState;
import com.auction.system.security.AuthUser;
import com.auction.system.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.security.Principal;

/**
 * STOMP over WebSocket. Public topics need no login; a JWT in the CONNECT frame makes the session's
 * principal the user id, so the event bus can target /user/queue/notifications on whichever node the
 * user happens to be connected to. Clients may not send to broker destinations directly.
 */
@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    private final AppProperties props;
    private final JwtService jwt;
    private final NodeState node;

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        String[] origins = props.security().corsOriginList().toArray(String[]::new);
        registry.addEndpoint("/ws").setAllowedOriginPatterns(origins);
        registry.addEndpoint("/ws").setAllowedOriginPatterns(origins).withSockJS();
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue").setHeartbeatValue(new long[]{10_000, 10_000})
                .setTaskScheduler(heartbeatScheduler());
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    private org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler heartbeatScheduler() {
        var s = new org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler();
        s.setPoolSize(1);
        s.setThreadNamePrefix("ws-heartbeat-");
        s.initialize();
        return s;
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor acc = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (acc == null) return message;
                if (StompCommand.CONNECT.equals(acc.getCommand())) {
                    String auth = acc.getFirstNativeHeader("Authorization");
                    if (auth != null && auth.startsWith("Bearer ")) {
                        jwt.verify(auth.substring(7)).ifPresent(u -> acc.setUser(new StompPrincipal(u)));
                    }
                } else if (StompCommand.SEND.equals(acc.getCommand())) {
                    throw new IllegalArgumentException("Sending over the socket is not supported; use the REST API");
                } else if (StompCommand.SUBSCRIBE.equals(acc.getCommand())) {
                    String dest = acc.getDestination();
                    if (dest != null && dest.startsWith("/user/") && acc.getUser() == null) {
                        throw new IllegalArgumentException("Log in to receive personal notifications");
                    }
                    if (dest != null && dest.startsWith("/queue/")) {
                        throw new IllegalArgumentException("Subscribe through /user/queue/...");
                    }
                }
                return message;
            }
        });
    }

    @EventListener
    public void onConnect(SessionConnectedEvent e) { node.wsOpened(); }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent e) { node.wsClosed(); }

    /** Principal whose name is the user id, which is what convertAndSendToUser targets. */
    public record StompPrincipal(AuthUser user) implements Principal {
        @Override public String getName() { return user.id().toString(); }
    }
}
