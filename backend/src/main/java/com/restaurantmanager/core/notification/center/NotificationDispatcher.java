package com.restaurantmanager.core.notification.center;

import com.restaurantmanager.core.notification.push.PushGateway;
import com.restaurantmanager.core.notification.push.PushNotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

/**
 * Delivers stored notifications after their transaction committed: a live event on the recipient's own topic
 * ({@code /topic/notifications.<userId>}, which only that user may subscribe to) so open pages update the bell at
 * once, and a push message to their registered devices. A failed push is retried with growing pauses; a notification
 * that was stored but never dispatched (for example the server stopped right after the commit) is picked up by the
 * same retry job (only once it has been PENDING for two minutes, so it does not race the after-commit dispatch). A
 * notification already SENT or SKIPPED is never sent again: the status is read again just before sending.
 */
@Component
public class NotificationDispatcher {
    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);
    static final int MAX_ATTEMPTS = 5;
    /** A PENDING row older than this was never dispatched after its commit. */
    private static final Duration STUCK_AFTER = Duration.ofMinutes(2);

    private final UserNotificationRepository repository;
    private final PushNotificationService push;
    private final SimpMessagingTemplate messaging;
    private final ExecutorService executor;
    private final TransactionTemplate tx;
    private final boolean retryEnabled;

    public NotificationDispatcher(UserNotificationRepository repository, PushNotificationService push,
                                  SimpMessagingTemplate messaging, @Qualifier("notificationExecutor") ExecutorService executor,
                                  PlatformTransactionManager transactionManager,
                                  @Value("${app.notifications.retry-enabled:true}") boolean retryEnabled) {
        this.repository = repository;
        this.push = push;
        this.messaging = messaging;
        this.executor = executor;
        this.tx = new TransactionTemplate(transactionManager);
        this.retryEnabled = retryEnabled;
    }

    public static String topic(UUID userId) {
        return "/topic/notifications." + userId;
    }

    void dispatchAsync(List<UUID> ids) {
        executor.execute(() -> ids.forEach(this::deliverSafely));
    }

    private void deliverSafely(UUID id) {
        try {
            deliver(id);
        } catch (RuntimeException ex) {
            log.warn("Notification {} delivery failed: {}", id, ex.getMessage());
        }
    }

    /** Delivers one notification if it still needs it. Public for the retry job and tests. */
    public void deliver(UUID id) {
        UserNotificationEntity n = tx.execute(status -> repository.findById(id).orElse(null));
        if (n == null || n.getDeliveryStatus() == DeliveryStatus.SENT || n.getDeliveryStatus() == DeliveryStatus.SKIPPED) {
            return;
        }
        live(n);
        DeliveryStatus outcome;
        String error = null;
        if (!push.enabled(n.getType().category())) {
            outcome = DeliveryStatus.SKIPPED;
        } else {
            try {
                push.sendNow(List.of(n.getRecipientUserId()), n.getTitle(), n.getMessage(), pushData(n));
                outcome = DeliveryStatus.SENT;
            } catch (PushGateway.DeliveryFailed | org.springframework.dao.DataAccessException ex) {
                outcome = DeliveryStatus.FAILED;
                error = ex.getMessage();
            }
        }
        DeliveryStatus result = outcome;
        String failure = error;
        tx.executeWithoutResult(status -> repository.findById(id).ifPresent(row -> {
            row.setDeliveryAttempts(row.getDeliveryAttempts() + 1);
            row.setDeliveryStatus(result);
            if (result == DeliveryStatus.FAILED) {
                row.setLastDeliveryError(failure == null ? "Push failed" : failure.substring(0, Math.min(failure.length(), 500)));
                row.setNextAttemptAt(row.getDeliveryAttempts() >= MAX_ATTEMPTS ? null : Instant.now().plus(backoff(row.getDeliveryAttempts())));
            } else {
                row.setDeliveredAt(Instant.now());
                row.setNextAttemptAt(null);
                row.setLastDeliveryError(null);
            }
            repository.save(row);
        }));
    }

    /** 1, 2, 4, 8 minutes... */
    static Duration backoff(int attempts) {
        return Duration.ofMinutes(1L << Math.max(0, Math.min(attempts - 1, 6)));
    }

    /** Retries failed pushes and dispatches notifications that were stored but never sent. */
    @Scheduled(fixedDelayString = "${app.notifications.retry-interval-ms:60000}", initialDelayString = "${app.notifications.retry-initial-delay-ms:60000}")
    public void retryDue() {
        if (!retryEnabled) return;
        Instant now = Instant.now();
        List<UserNotificationEntity> due = tx.execute(status -> repository.dueForDelivery(
                List.of(DeliveryStatus.PENDING, DeliveryStatus.FAILED), now, now.minus(STUCK_AFTER), PageRequest.of(0, 100)));
        if (due == null) return;
        for (UserNotificationEntity n : due) {
            if (n.getDeliveryStatus() == DeliveryStatus.FAILED && (n.getNextAttemptAt() == null || n.getDeliveryAttempts() >= MAX_ATTEMPTS)) {
                continue; // gave up: stays FAILED for the record, the in-app notification is still there
            }
            deliverSafely(n.getId());
        }
    }

    @Scheduled(cron = "${app.notifications.purge-cron:0 15 4 * * *}", zone = "${app.timezone:Africa/Accra}")
    public void purgeExpired() {
        Integer removed = tx.execute(status -> repository.deleteExpiredBefore(Instant.now().minus(Duration.ofDays(30))));
        if (removed != null && removed > 0) log.info("Removed {} expired notifications", removed);
    }

    private void live(UserNotificationEntity n) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("event", "NOTIFICATION_CREATED");
            payload.put("id", n.getId().toString());
            payload.put("type", n.getType().name());
            payload.put("module", n.getModule().name());
            payload.put("title", n.getTitle());
            payload.put("priority", n.getPriority().name());
            messaging.convertAndSend(topic(n.getRecipientUserId()), payload);
        } catch (RuntimeException ex) {
            log.debug("Live notification {} not sent: {}", n.getId(), ex.getMessage()); // the page also polls
        }
    }

    private static Map<String, String> pushData(UserNotificationEntity n) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("type", n.getType().name());
        data.put("notificationId", n.getId().toString());
        if (n.getActionUrl() != null) data.put("url", n.getActionUrl());
        return data;
    }
}
