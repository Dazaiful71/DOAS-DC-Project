package com.auction.system.service;

import com.auction.system.cluster.EventBus;
import com.auction.system.domain.Notification;
import com.auction.system.repo.NotificationRepository;
import com.auction.system.web.dto.Views;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Persists in-app notifications and pushes them live to the user on whatever node they are connected to. */
@Service
@RequiredArgsConstructor
public class NotificationService {
    private final NotificationRepository repo;
    private final EventBus bus;

    public void notify(UUID userId, String type, String title, String body, String link) {
        if (userId == null) return;
        Notification n = new Notification();
        n.setUserId(userId);
        n.setType(type);
        n.setTitle(title);
        n.setBody(body);
        n.setLink(link);
        repo.save(n);
        bus.publishToUser(userId, "notification", view(n));
    }

    public List<Views.NotificationView> list(UUID userId) {
        return repo.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, 50)).stream().map(this::view).toList();
    }

    public long unread(UUID userId) { return repo.countByUserIdAndReadFalse(userId); }

    @Transactional
    public void markAllRead(UUID userId) { repo.markAllRead(userId); }

    @Transactional
    public void markRead(UUID userId, UUID id) {
        repo.findById(id).filter(n -> n.getUserId().equals(userId)).ifPresent(n -> { n.setRead(true); repo.save(n); });
    }

    private Views.NotificationView view(Notification n) {
        return new Views.NotificationView(n.getId(), n.getType(), n.getTitle(), n.getBody(), n.getLink(), n.isRead(), n.getCreatedAt());
    }
}
