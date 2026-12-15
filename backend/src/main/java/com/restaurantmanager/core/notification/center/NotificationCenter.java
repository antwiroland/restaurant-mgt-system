package com.restaurantmanager.core.notification.center;

import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The one place every module sends notifications through. A module calls {@link #publish(Notice)} from inside the
 * transaction that makes the business change (approving a requisition, deciding leave, ...):
 * <ul>
 *   <li>the notification rows are written in that same transaction (transactional outbox): if the change rolls back
 *       nothing is notified, and a committed change always has its notifications;</li>
 *   <li>a person is notified once per event key, however often the event is processed, and once even when several of
 *       their roles qualify them;</li>
 *   <li>only active staff accounts are notified (employees without a login get nothing; once an account is linked,
 *       later events reach it);</li>
 *   <li>after commit, {@link NotificationDispatcher} sends the live update and the push message, and retries failed
 *       pushes.</li>
 * </ul>
 */
@Service
public class NotificationCenter {
    private static final Logger log = LoggerFactory.getLogger(NotificationCenter.class);

    private final UserNotificationRepository repository;
    private final UserRepository userRepository;
    private final NotificationDispatcher dispatcher;

    public NotificationCenter(UserNotificationRepository repository, UserRepository userRepository, NotificationDispatcher dispatcher) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.dispatcher = dispatcher;
    }

    /** Records the notice for each recipient not yet notified about this event. Returns how many were created. */
    @Transactional(propagation = Propagation.REQUIRED)
    public int publish(Notice notice) {
        Set<UUID> wanted = notice.recipients();
        if (wanted.isEmpty()) {
            return 0;
        }
        if (notice.title() == null || notice.title().isBlank() || notice.message() == null || notice.message().isBlank()) {
            throw new IllegalArgumentException("A notification needs a title and a message");
        }
        Set<UUID> recipients = new HashSet<>();
        for (UserEntity user : userRepository.findAllById(wanted)) {
            if (user.isActive() && user.getRole() != Role.CUSTOMER) {
                recipients.add(user.getId());
            }
        }
        recipients.removeAll(repository.recipientsAlreadyNotified(notice.eventKey(), recipients));
        if (recipients.isEmpty()) {
            return 0;
        }
        List<UUID> created = new ArrayList<>(recipients.size());
        for (UUID recipient : recipients) {
            UserNotificationEntity n = new UserNotificationEntity();
            n.setRecipientUserId(recipient);
            n.setType(notice.type());
            n.setModule(notice.type().module());
            n.setCategory(notice.type().category().name());
            n.setPriority(notice.priority());
            n.setTitle(clip(notice.title(), 160));
            n.setMessage(clip(notice.message(), 1000));
            n.setActionLabel(notice.actionUrl() == null ? null : clip(notice.actionLabel(), 60));
            n.setActionUrl(notice.actionUrl() == null ? null : clip(notice.actionUrl(), 500));
            n.setRelatedType(notice.relatedType());
            n.setRelatedId(notice.relatedId());
            n.setEventKey(notice.eventKey());
            n.setExpiresAt(notice.expiresAt());
            created.add(repository.save(n).getId());
        }
        log.debug("Notification {} ({}) for {} recipient(s)", notice.type(), notice.eventKey(), created.size());
        afterCommit(() -> dispatcher.dispatchAsync(created));
        return created.size();
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private static String clip(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }
}
