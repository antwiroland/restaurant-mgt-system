package com.restaurantmanager.core.notification.center;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.hr.common.PageResponse;
import com.restaurantmanager.core.security.UserPrincipal;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/**
 * The signed-in person's own notifications: the bell, the notification history page and their read state. Nobody can
 * read or change another person's notifications (other ids answer 404). Opening a linked record is checked again by
 * that record's own page and endpoint, so a notification never grants access by itself.
 */
@RestController
@RequestMapping("/notifications")
@PreAuthorize("isAuthenticated()")
public class NotificationController {
    private final UserNotificationRepository repository;

    public NotificationController(UserNotificationRepository repository) {
        this.repository = repository;
    }

    public record NotificationView(UUID id, String type, String module, String category, String priority, String title,
                                   String message, String actionLabel, String actionUrl, String relatedType, UUID relatedId,
                                   Instant createdAt, Instant readAt, Instant expiresAt, boolean read) {
        static NotificationView of(UserNotificationEntity n) {
            return new NotificationView(n.getId(), n.getType().name(), n.getModule().name(), n.getCategory(), n.getPriority().name(),
                    n.getTitle(), n.getMessage(), n.getActionLabel(), n.getActionUrl(), n.getRelatedType(), n.getRelatedId(),
                    n.getCreatedAt(), n.getReadAt(), n.getExpiresAt(), n.getReadAt() != null);
        }
    }

    public record UnreadCount(long total, Map<NotificationModule, Long> byModule) {}

    @GetMapping
    @Transactional(readOnly = true)
    public PageResponse<NotificationView> list(@AuthenticationPrincipal UserPrincipal principal,
                                               @RequestParam(required = false) NotificationModule module,
                                               @RequestParam(defaultValue = "false") boolean unread,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return PageResponse.of(repository.inbox(principal.userId(), module, unread, Instant.now(), pageable), NotificationView::of);
    }

    @GetMapping("/unread-count")
    @Transactional(readOnly = true)
    public UnreadCount unreadCount(@AuthenticationPrincipal UserPrincipal principal) {
        Instant now = Instant.now();
        Map<NotificationModule, Long> byModule = new EnumMap<>(NotificationModule.class);
        for (Object[] row : repository.unreadByModule(principal.userId(), now)) {
            byModule.put((NotificationModule) row[0], (Long) row[1]);
        }
        return new UnreadCount(byModule.values().stream().mapToLong(Long::longValue).sum(), byModule);
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public NotificationView get(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        return NotificationView.of(own(principal, id));
    }

    @PostMapping("/{id}/read")
    @Transactional
    public NotificationView markRead(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        UserNotificationEntity n = own(principal, id);
        if (n.getReadAt() == null) {
            n.setReadAt(Instant.now());
            repository.save(n);
        }
        return NotificationView.of(n);
    }

    @PostMapping("/{id}/unread")
    @Transactional
    public NotificationView markUnread(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        UserNotificationEntity n = own(principal, id);
        n.setReadAt(null);
        return NotificationView.of(repository.save(n));
    }

    public record MarkedRead(int updated) {}

    @PostMapping("/read-all")
    @Transactional
    public MarkedRead markAllRead(@AuthenticationPrincipal UserPrincipal principal,
                                  @RequestParam(required = false) NotificationModule module) {
        return new MarkedRead(repository.markAllRead(principal.userId(), module, Instant.now()));
    }

    private UserNotificationEntity own(UserPrincipal principal, UUID id) {
        return repository.findByIdAndRecipientUserId(id, principal.userId())
                .orElseThrow(() -> new ApiException(404, "Notification not found"));
    }
}
