package com.restaurantmanager.core.hr.schedule;

import com.restaurantmanager.core.notification.center.Notice;
import com.restaurantmanager.core.notification.center.NotificationCenter;
import com.restaurantmanager.core.notification.center.NotificationType;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Collection;
import java.util.HexFormat;

/**
 * Schedule notifications through the central {@link NotificationCenter}. Employees are sent to their own schedule,
 * managers to the branch schedule. Employees without a login are skipped by the center.
 *
 * <p>These events carry no record id, so their event key is the type, the text and the minute: the same change
 * processed twice in a row notifies once, while publishing the same week again later does notify again.
 */
@Component
public class ScheduleNotifier {
    private static final String MY_SCHEDULE = "/hr/my-schedule";
    private static final String BRANCH_SCHEDULE = "/hr/schedule";

    private final NotificationCenter notifications;

    public ScheduleNotifier(NotificationCenter notifications) {
        this.notifications = notifications;
    }

    public void schedulePublished(Collection<java.util.UUID> userIds, String period) {
        send(NotificationType.SCHEDULE_PUBLISHED, userIds, "Your Schedule Is Out",
                "Shifts for " + period + " have been published.", MY_SCHEDULE);
    }

    public void shiftChanged(Collection<java.util.UUID> userIds, String when) {
        send(NotificationType.SHIFT_CHANGED, userIds, "Shift Changed", "Your shift on " + when + " was updated.", MY_SCHEDULE);
    }

    public void shiftCancelled(Collection<java.util.UUID> userIds, String when) {
        send(NotificationType.SHIFT_CHANGED, userIds, "Shift Cancelled", "Your shift on " + when + " was cancelled.", MY_SCHEDULE);
    }

    public void swapRequested(Collection<java.util.UUID> approverUserIds, String who) {
        send(NotificationType.SHIFT_SWAP_REQUESTED, approverUserIds, "Shift Swap Request", who + " asked to swap a shift.", BRANCH_SCHEDULE);
    }

    public void swapDecided(Collection<java.util.UUID> userIds, boolean approved, String when) {
        send(NotificationType.SHIFT_SWAP_DECIDED, userIds, approved ? "Shift Swap Approved" : "Shift Swap Declined",
                "The swap for " + when + (approved ? " was approved. Check your schedule." : " was declined."), MY_SCHEDULE);
    }

    /** {@code why}: "has left", "is on leave"... */
    public void shiftsReleased(Collection<java.util.UUID> managerUserIds, String who, int count, String why) {
        send(NotificationType.SHIFTS_NEED_COVER, managerUserIds, "Shifts Need Cover", who + " " + why + "; " + count + " upcoming shift"
                + (count == 1 ? " is" : "s are") + " now open.", BRANCH_SCHEDULE);
    }

    public void openShiftClaimed(Collection<java.util.UUID> managerUserIds, String who, String when) {
        send(NotificationType.OPEN_SHIFT_CLAIMED, managerUserIds, "Open Shift Taken", who + " took the open shift on " + when + ".", BRANCH_SCHEDULE);
    }

    private void send(NotificationType type, Collection<java.util.UUID> userIds, String title, String body, String url) {
        if (userIds == null || userIds.isEmpty()) return;
        long minute = Instant.now().getEpochSecond() / 60;
        notifications.publish(Notice.of(type, "schedule:" + type + ":" + digest(title + "|" + body) + ":" + minute)
                .to(userIds).title(title).message(body).action(url));
    }

    private static String digest(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 12);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
