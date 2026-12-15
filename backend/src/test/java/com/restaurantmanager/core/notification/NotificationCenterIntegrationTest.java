package com.restaurantmanager.core.notification;

import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.notification.center.Notice;
import com.restaurantmanager.core.notification.center.NotificationCenter;
import com.restaurantmanager.core.notification.center.NotificationType;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.security.WebSocketTopicAuthorizer;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The central notification store: one row per person and event, only after the business change commits, owner-only. */
class NotificationCenterIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private NotificationCenter center;
    @Autowired
    private TransactionTemplate transactions;
    @Autowired
    private WebSocketTopicAuthorizer topics;

    private UserEntity ama;
    private UserEntity kojo;

    @BeforeEach
    void people() {
        ama = createUser("Ama Owusu", "+233240100001", "ama@example.com", "Password1!", Role.MANAGER);
        kojo = createUser("Kojo Mensah", "+233240100002", "kojo@example.com", "Password1!", Role.CHEF);
    }

    private Notice notice(String key, UserEntity... to) {
        Notice n = Notice.of(NotificationType.SYSTEM_ALERT, key).title("Hello").message("A message").action("/dashboard");
        for (UserEntity u : to) n.to(u.getId());
        return n;
    }

    @Test
    void theSameEventNeverNotifiesTheSamePersonTwice() {
        center.publish(notice("event-1", kojo));
        center.publish(notice("event-1", kojo, ama));
        center.publish(notice("event-1", kojo, ama));
        assertThat(userNotificationRepository.findAll()).hasSize(2);
        assertThat(userNotificationRepository.findAll()).extracting(n -> n.getRecipientUserId())
                .containsExactlyInAnyOrder(kojo.getId(), ama.getId());
    }

    @Test
    void aFailedBusinessChangeLeavesNoNotification() {
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
            center.publish(notice("event-2", kojo));
            throw new IllegalStateException("the business operation failed");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(userNotificationRepository.findAll()).isEmpty();
    }

    @Test
    void theActorCustomersAndInactiveAccountsAreLeftOut() {
        UserEntity customer = createUser("Cee Customer", "+233240100003", "cee@example.com", "Password1!", Role.CUSTOMER);
        UserEntity gone = createUser("Old Staff", "+233240100004", "old@example.com", "Password1!", Role.CASHIER);
        gone.setActive(false);
        userRepository.save(gone);
        center.publish(notice("event-3", ama, kojo, customer, gone).actor(ama.getId()));
        assertThat(userNotificationRepository.findAll()).extracting(n -> n.getRecipientUserId()).containsExactly(kojo.getId());
        // the default action label comes from the event type, and the row is persisted before delivery
        assertThat(userNotificationRepository.findAll().get(0).getActionLabel()).isNotBlank();
    }

    @Test
    void onlyTheOwnerMaySubscribeToTheirLiveFeed() {
        String topic = "/topic/notifications." + kojo.getId();
        assertThat(topics.canSubscribe(new UserPrincipal(kojo.getId(), kojo.getRole(), null), topic)).isTrue();
        assertThat(topics.canSubscribe(new UserPrincipal(ama.getId(), Role.ADMIN, null), topic)).isFalse();
        assertThat(topics.canSubscribe(null, topic)).isFalse();
    }
}
