package com.restaurantmanager.core.notification.center;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface UserNotificationRepository extends JpaRepository<UserNotificationEntity, UUID> {

    @Query("select n.recipientUserId from UserNotificationEntity n where n.eventKey = :eventKey and n.recipientUserId in :recipients")
    Set<UUID> recipientsAlreadyNotified(@Param("eventKey") String eventKey, @Param("recipients") Collection<UUID> recipients);

    Optional<UserNotificationEntity> findByIdAndRecipientUserId(UUID id, UUID recipientUserId);

    @Query("select n from UserNotificationEntity n where n.recipientUserId = :user"
            + " and (:module is null or n.module = :module)"
            + " and (:unreadOnly = false or n.readAt is null)"
            + " and (n.expiresAt is null or n.expiresAt > :now)"
            + " order by n.createdAt desc, n.id desc")
    Page<UserNotificationEntity> inbox(@Param("user") UUID user, @Param("module") NotificationModule module,
                                       @Param("unreadOnly") boolean unreadOnly, @Param("now") Instant now, Pageable pageable);

    @Query("select count(n) from UserNotificationEntity n where n.recipientUserId = :user and n.readAt is null"
            + " and (n.expiresAt is null or n.expiresAt > :now)")
    long unreadCount(@Param("user") UUID user, @Param("now") Instant now);

    @Query("select n.module, count(n) from UserNotificationEntity n where n.recipientUserId = :user and n.readAt is null"
            + " and (n.expiresAt is null or n.expiresAt > :now) group by n.module")
    List<Object[]> unreadByModule(@Param("user") UUID user, @Param("now") Instant now);

    @Modifying
    @Query("update UserNotificationEntity n set n.readAt = :now where n.recipientUserId = :user and n.readAt is null"
            + " and (:module is null or n.module = :module)")
    int markAllRead(@Param("user") UUID user, @Param("module") NotificationModule module, @Param("now") Instant now);

    /** Notifications whose push still has to be (re)tried. */
    @Query("select n from UserNotificationEntity n where n.deliveryStatus in :statuses"
            + " and (n.nextAttemptAt is null or n.nextAttemptAt <= :now) and n.createdAt <= :createdBefore order by n.createdAt")
    List<UserNotificationEntity> dueForDelivery(@Param("statuses") Collection<DeliveryStatus> statuses, @Param("now") Instant now,
                                                @Param("createdBefore") Instant createdBefore, Pageable pageable);

    @Modifying
    @Query("delete from UserNotificationEntity n where n.expiresAt is not null and n.expiresAt < :before")
    int deleteExpiredBefore(@Param("before") Instant before);
}
