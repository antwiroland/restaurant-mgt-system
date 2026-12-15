package com.restaurantmanager.core.security;

import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.order.GroupOrderSessionRepository;
import com.restaurantmanager.core.order.GroupSessionParticipantRepository;
import com.restaurantmanager.core.order.OrderEntity;
import com.restaurantmanager.core.order.OrderRepository;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.access.StorePermission;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Who may subscribe to which STOMP topic. Everything not listed is refused.
 *
 * <ul>
 *   <li>Public (no sign-in): a table's own topics, guarded by its secret QR token
 *   ({@code /topic/public.tables.{token}.orders|requests|courses}), the pickup board ping and the table status board.</li>
 *   <li>Course dining ({@code /topic/dining.courses[.{branchId}]}): floor staff; staff tied to a branch only get their
 *   branch's topic, everyone else (admins, staff without a branch) may follow every branch.</li>
 *   <li>Floor staff (admin, manager, cashier): new orders, status changes, payments, service requests, deliveries.</li>
 *   <li>Managers and admins: inventory and low-rating alerts.</li>
 *   <li>Store low-stock alerts ({@code /topic/store.alerts}): staff with the {@code store.view} permission.</li>
 *   <li>One order ({@code /topic/orders.{id}[.payments|.delivery]}): floor staff, the order's customer, its rider.</li>
 *   <li>A group order ({@code /topic/group.{code}}): its participants and floor staff.</li>
 * </ul>
 * HR officers have no floor access, so they get none of the staff topics.
 */
@Component
public class WebSocketTopicAuthorizer {
    private static final Set<Role> FLOOR_STAFF = EnumSet.of(Role.ADMIN, Role.MANAGER, Role.CASHIER);
    private static final Set<Role> MANAGERS = EnumSet.of(Role.ADMIN, Role.MANAGER);

    private static final Pattern PUBLIC_TABLE = Pattern.compile("^/topic/public\\.tables\\.[A-Za-z0-9_-]{8,128}\\.(orders|requests|courses)$");
    private static final Pattern ORDER = Pattern.compile(
            "^/topic/orders\\.([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})(\\.payments|\\.delivery)?$");
    private static final Pattern GROUP = Pattern.compile("^/topic/group\\.([A-Za-z0-9-]{3,64})$");
    /** A person's own notifications: only that signed-in user may listen. */
    private static final Pattern NOTIFICATIONS = Pattern.compile("^/topic/notifications\\.([0-9a-fA-F-]{36})$");
    private static final Pattern DINING_BRANCH = Pattern.compile(
            "^/topic/dining\\.courses\\.([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})$");

    private final OrderRepository orderRepository;
    private final GroupOrderSessionRepository groupSessionRepository;
    private final GroupSessionParticipantRepository participantRepository;
    private final StoreAccessService storeAccessService;
    private final com.restaurantmanager.core.kitchen.KitchenAccessService kitchenAccessService;

    public WebSocketTopicAuthorizer(OrderRepository orderRepository,
                                    GroupOrderSessionRepository groupSessionRepository,
                                    GroupSessionParticipantRepository participantRepository,
                                    StoreAccessService storeAccessService,
                                    com.restaurantmanager.core.kitchen.KitchenAccessService kitchenAccessService) {
        this.orderRepository = orderRepository;
        this.groupSessionRepository = groupSessionRepository;
        this.participantRepository = participantRepository;
        this.storeAccessService = storeAccessService;
        this.kitchenAccessService = kitchenAccessService;
    }

    /** @param principal the signed-in user, or {@code null} for an anonymous connection */
    @Transactional(readOnly = true)
    public boolean canSubscribe(UserPrincipal principal, String destination) {
        if (destination == null) {
            return false;
        }
        if (PUBLIC_TABLE.matcher(destination).matches()
                || destination.equals("/topic/public.pickup-board")
                || destination.equals("/topic/tables.status")) {
            return true;
        }
        if (principal == null || principal.role() == null) {
            return false;
        }
        Role role = principal.role();
        Matcher own = NOTIFICATIONS.matcher(destination);
        if (own.matches()) {
            return principal.userId() != null && principal.userId().toString().equalsIgnoreCase(own.group(1));
        }
        switch (destination) {
            case "/topic/orders.new", "/topic/orders.status" -> {
                // the kitchen display listens here too
                return FLOOR_STAFF.contains(role) || (role == Role.CHEF
                        && kitchenAccessService.access(principal).has(com.restaurantmanager.core.kitchen.KitchenPermission.VIEW_ORDERS));
            }
            case "/topic/payments.status", "/topic/payments.failed", "/topic/service-requests" -> {
                return FLOOR_STAFF.contains(role);
            }
            case "/topic/dining.courses" -> {
                return FLOOR_STAFF.contains(role) && !branchScoped(principal);
            }
            case "/topic/deliveries" -> {
                return FLOOR_STAFF.contains(role) || role == Role.RIDER;
            }
            case "/topic/inventory.alerts" -> {
                return MANAGERS.contains(role) || (role == Role.CHEF
                        && kitchenAccessService.access(principal).has(com.restaurantmanager.core.kitchen.KitchenPermission.VIEW_STOCK));
            }
            case "/topic/feedback.alerts" -> {
                return MANAGERS.contains(role);
            }
            case "/topic/store.alerts" -> {
                return role != Role.CUSTOMER && role != Role.HR && storeAccessService.access(principal).has(StorePermission.VIEW);
            }
            default -> {
                // per order or per group below
            }
        }
        Matcher dining = DINING_BRANCH.matcher(destination);
        if (dining.matches()) {
            return FLOOR_STAFF.contains(role)
                    && (!branchScoped(principal) || principal.branchId().toString().equalsIgnoreCase(dining.group(1)));
        }
        Matcher order = ORDER.matcher(destination);
        if (order.matches()) {
            if (FLOOR_STAFF.contains(role)) {
                return true;
            }
            OrderEntity entity = orderRepository.findById(UUID.fromString(order.group(1))).orElse(null);
            if (entity == null) {
                return false;
            }
            return principal.userId().equals(entity.getCustomerUserId())
                    || (role == Role.RIDER && principal.userId().equals(entity.getRiderUserId()));
        }
        Matcher group = GROUP.matcher(destination);
        if (group.matches()) {
            if (FLOOR_STAFF.contains(role)) {
                return true;
            }
            return groupSessionRepository.findBySessionCodeIgnoreCase(group.group(1))
                    .map(session -> session.getHostUserId().equals(principal.userId())
                            || participantRepository.findBySessionIdAndUserId(session.getId(), principal.userId()).isPresent())
                    .orElse(false);
        }
        return false;
    }

    /** Managers and cashiers tied to one branch see only that branch's floor, as in the REST API. */
    private static boolean branchScoped(UserPrincipal principal) {
        return (principal.role() == Role.MANAGER || principal.role() == Role.CASHIER || principal.role() == Role.CHEF) && principal.branchId() != null;
    }
}
