package com.restaurantmanager.core.order;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.OverrideActionType;
import com.restaurantmanager.core.common.Pagination;
import com.restaurantmanager.core.common.PhoneNormalizer;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.common.TokenType;
import com.restaurantmanager.core.config.CacheConfig;
import com.restaurantmanager.core.menu.MenuModifierGroupEntity;
import com.restaurantmanager.core.menu.MenuModifierGroupRepository;
import com.restaurantmanager.core.menu.MenuModifierOptionEntity;
import com.restaurantmanager.core.menu.MenuModifierOptionRepository;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.menu.MenuItemRepository;
import com.restaurantmanager.core.menu.ModifierSelectionType;
import com.restaurantmanager.core.order.dto.GroupAddItemsRequest;
import com.restaurantmanager.core.order.dto.GroupUpdateItemRequest;
import com.restaurantmanager.core.order.dto.GroupCartItemResponse;
import com.restaurantmanager.core.order.dto.GroupCreateSessionRequest;
import com.restaurantmanager.core.order.dto.GroupFinalizeRequest;
import com.restaurantmanager.core.order.dto.GroupJoinRequest;
import com.restaurantmanager.core.order.dto.GroupJoinResponse;
import com.restaurantmanager.core.order.dto.GroupParticipantCartResponse;
import com.restaurantmanager.core.order.dto.GroupParticipantResponse;
import com.restaurantmanager.core.order.dto.GroupSessionResponse;
import com.restaurantmanager.core.order.dto.GroupViewResponse;
import com.restaurantmanager.core.order.dto.OrderCancelRequest;
import com.restaurantmanager.core.order.dto.OrderCreateItemRequest;
import com.restaurantmanager.core.order.dto.OrderCreateRequest;
import com.restaurantmanager.core.order.dto.OrderItemModifierResponse;
import com.restaurantmanager.core.order.dto.OrderItemResponse;
import com.restaurantmanager.core.order.dto.OrderResponse;
import com.restaurantmanager.core.order.dto.OrderStatusUpdateRequest;
import com.restaurantmanager.core.order.dto.OrderPublicStatusView;
import com.restaurantmanager.core.order.dto.PublicOrderTrackingResponse;
import com.restaurantmanager.core.order.dto.PublicTableOrderCreateRequest;
import com.restaurantmanager.core.order.dto.TableBillResponse;
import com.restaurantmanager.core.payment.PaymentRepository;
import com.restaurantmanager.core.payment.PaymentStatus;
import com.restaurantmanager.core.notification.whatsapp.WhatsAppService;
import com.restaurantmanager.core.security.JwtService;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.table.RestaurantTableEntity;
import com.restaurantmanager.core.table.RestaurantTableRepository;
import com.restaurantmanager.core.table.TableRealtimePublisher;
import com.restaurantmanager.core.table.TableStatus;
import com.restaurantmanager.core.table.qr.TableSessionService;
import com.restaurantmanager.core.delivery.DeliveryService;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class OrderService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrderService.class);
    private static final Instant MIN_FILTER_INSTANT = Instant.EPOCH;
    private static final Instant MAX_FILTER_INSTANT = Instant.parse("9999-12-31T23:59:59Z");

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderItemModifierRepository orderItemModifierRepository;
    private final MenuItemRepository menuItemRepository;
    private final MenuModifierGroupRepository modifierGroupRepository;
    private final MenuModifierOptionRepository modifierOptionRepository;
    private final RestaurantTableRepository tableRepository;
    private final JwtService jwtService;
    private final GroupOrderSessionRepository groupOrderSessionRepository;
    private final GroupSessionParticipantRepository groupSessionParticipantRepository;
    private final GroupSessionItemRepository groupSessionItemRepository;
    private final UserRepository userRepository;
    private final OrderRealtimePublisher realtimePublisher;
    private final PaymentRepository paymentRepository;
    private final WhatsAppService whatsAppService;
    private final OrderPricingService pricingService;
    private OrderTrackingService trackingService;
    private final TableSessionService tableSessionService;
    private final com.restaurantmanager.core.table.TableSittingService tableSitting;
    private final DeliveryService deliveryService;
    private final com.restaurantmanager.core.inventory.InventoryService inventoryService;
    private final OrderBranchResolver branchResolver;
    private com.restaurantmanager.core.settings.SettingsService settings;
    private com.restaurantmanager.core.settings.TemplatedEmailService emails;
    private com.restaurantmanager.core.profile.RestaurantProfileService profile;
    private String publicWebUrl;

    @org.springframework.beans.factory.annotation.Autowired
    void setSettings(com.restaurantmanager.core.settings.SettingsService settings, com.restaurantmanager.core.settings.TemplatedEmailService emails, com.restaurantmanager.core.profile.RestaurantProfileService profile,
                     @org.springframework.beans.factory.annotation.Value("${app.public-web-url:http://localhost:3000}") String publicWebUrl) {
        this.settings = settings;
        this.emails = emails;
        this.profile = profile;
        this.publicWebUrl = publicWebUrl.replaceAll("/+$", "");
    }
    private final CacheManager cacheManager;
    private final TableRealtimePublisher tableRealtimePublisher;
    private final com.restaurantmanager.core.notification.push.PushNotificationService pushNotifications;
    private final com.restaurantmanager.core.reservation.ReservationTableHolds reservationTableHolds;
    private final org.springframework.context.ApplicationEventPublisher events;

    public OrderService(OrderRepository orderRepository,
                        OrderItemRepository orderItemRepository,
                        OrderItemModifierRepository orderItemModifierRepository,
                        MenuItemRepository menuItemRepository,
                        MenuModifierGroupRepository modifierGroupRepository,
                        MenuModifierOptionRepository modifierOptionRepository,
                        RestaurantTableRepository tableRepository,
                        JwtService jwtService,
                        GroupOrderSessionRepository groupOrderSessionRepository,
                        GroupSessionParticipantRepository groupSessionParticipantRepository,
                        GroupSessionItemRepository groupSessionItemRepository,
                        UserRepository userRepository,
                        OrderRealtimePublisher realtimePublisher,
                        PaymentRepository paymentRepository,
                        WhatsAppService whatsAppService,
                        OrderPricingService pricingService,
                        TableSessionService tableSessionService, com.restaurantmanager.core.table.TableSittingService tableSitting,
                        DeliveryService deliveryService,
                        com.restaurantmanager.core.inventory.InventoryService inventoryService,
                        OrderBranchResolver branchResolver,
            com.restaurantmanager.core.notification.push.PushNotificationService pushNotifications,
                        CacheManager cacheManager,
                        TableRealtimePublisher tableRealtimePublisher,
                        com.restaurantmanager.core.reservation.ReservationTableHolds reservationTableHolds,
                        org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.reservationTableHolds = reservationTableHolds;
        this.cacheManager = cacheManager;
        this.tableRealtimePublisher = tableRealtimePublisher;
        this.pushNotifications = pushNotifications;
        this.branchResolver = branchResolver;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.orderItemModifierRepository = orderItemModifierRepository;
        this.menuItemRepository = menuItemRepository;
        this.modifierGroupRepository = modifierGroupRepository;
        this.modifierOptionRepository = modifierOptionRepository;
        this.tableRepository = tableRepository;
        this.jwtService = jwtService;
        this.groupOrderSessionRepository = groupOrderSessionRepository;
        this.groupSessionParticipantRepository = groupSessionParticipantRepository;
        this.groupSessionItemRepository = groupSessionItemRepository;
        this.userRepository = userRepository;
        this.realtimePublisher = realtimePublisher;
        this.paymentRepository = paymentRepository;
        this.whatsAppService = whatsAppService;
        this.pricingService = pricingService;
        this.tableSessionService = tableSessionService;
        this.tableSitting = tableSitting;
        this.deliveryService = deliveryService;
        this.inventoryService = inventoryService;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setTrackingService(OrderTrackingService trackingService) {
        this.trackingService = trackingService;
    }

    @Transactional
    public OrderResponse createOrder(OrderCreateRequest request, UserPrincipal principal) {
        return createOrder(request, principal, null);
    }

    /** {@code clientChannel} is the customer app's {@link OrderChannel#HEADER} value; see {@link OrderChannel#resolve}. */
    @Transactional
    public OrderResponse createOrder(OrderCreateRequest request, UserPrincipal principal, String clientChannel) {
        return createOrderInternal(request, principal, null, null, null, null, OrderChannel.resolve(principal, clientChannel));
    }
        
    /**
     * Course dining: places one batch of a meal (one course at one station, or dishes sent straight away) through the
     * normal order path, so pricing, stock, taxes, the table's bill and the kitchen work exactly as for any order.
     * A held batch is created in {@link OrderStatus#HELD} and only reaches the kitchen when its course is released.
     */
    @Transactional
    public OrderResponse createDiningOrder(OrderCreateRequest request, UserPrincipal principal, String guestName,
                                           String guestPhone, DiningPlacement placement) {
        return createOrderInternal(request, principal, null, blankToNull(guestName), normalizePhone(guestPhone), placement,
                OrderChannel.resolve(principal, null));
    }

    @Transactional
    public OrderResponse createPublicDineInOrder(PublicTableOrderCreateRequest request) {
        OrderCreateRequest internalRequest = new OrderCreateRequest(
                OrderType.DINE_IN,
                null,
                request.tableToken(),
                request.items(),
                null,
                null,
                null,
                null,
                request.notes(),
                request.promoCode(),
                null
        );
        return createOrderInternal(internalRequest, null, null, blankToNull(request.guestName()), normalizePhone(request.guestPhone()), null,
                OrderChannel.QR);
    }

    /**
     * Rules for orders customers place themselves (app, web, table QR), from Settings > Orders and Settings > Tables
     * for the order's branch (a branch override wins over the organisation value). Staff orders at the POS are exempt.
     */
    private void enforceCustomerOrderRules(OrderEntity order) {
        UUID branchId = order.getBranch() == null ? null : order.getBranch().getId();
        if (order.getType() == OrderType.DINE_IN) {
            if (!settings.tables(branchId).qrOrderingEnabled()) {
                throw new ApiException(403, "Ordering from the table is switched off. Please order with a member of staff.");
            }
            return;
        }
        var rules = settings.orders(branchId);
        if (!rules.acceptingOnlineOrders()) {
            throw new ApiException(503, rules.pausedMessage() != null ? rules.pausedMessage()
                    : "We are not taking online orders right now. Please try again later.");
        }
        if (order.getType() == OrderType.PICKUP && !rules.pickupEnabled()) {
            throw new ApiException(400, "Pickup orders are not available right now");
        }
        if (order.getType() == OrderType.DELIVERY && !rules.deliveryEnabled()) {
            throw new ApiException(400, "Delivery is not available right now");
        }
        if (rules.minimumOrderAmount() != null && order.getSubtotal().compareTo(rules.minimumOrderAmount()) < 0) {
            throw new ApiException(400, "The minimum order is " + profile.currency() + " " + rules.minimumOrderAmount().toPlainString());
        }
    }

    /** Digits with an optional leading +, so staff can dial it and MoMo accepts it. */
    private static String normalizePhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String trimmed = phone.trim();
        String digits = trimmed.replaceAll("[^0-9]", "");
        return trimmed.startsWith("+") ? "+" + digits : digits;
    }

    @Transactional(readOnly = true)
    public Pagination.PagedResult<OrderResponse> listOrders(UserPrincipal principal, LocalDate from, LocalDate to,
                                                             OrderStatus status, OrderType type,
                                                             Pagination.Params params) {
        UUID customerId = principal.role() == Role.CUSTOMER ? principal.userId() : null;
        UUID branchId = isBranchScopedStaff(principal) ? principal.branchId() : null;
        Instant fromInstant = from == null ? MIN_FILTER_INSTANT : from.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant toInstant = to == null ? MAX_FILTER_INSTANT : to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        PageRequest pageable = PageRequest.of(params.page(), params.size(), Sort.by("createdAt").descending());
        org.springframework.data.domain.Page<OrderEntity> page =
                orderRepository.findVisibleOrdersPage(customerId, branchId, status, type, fromInstant, toInstant, pageable);
        return new Pagination.PagedResult<>(toResponses(page.getContent()), page.getTotalElements());
    }

    /** An order by its full id or the short number staff see (at least 6 of the id's leading characters). */
    @Transactional(readOnly = true)
    public OrderResponse lookupByNumber(String number, UserPrincipal principal) {
        String cleaned = number == null ? "" : number.trim().replaceFirst("^#", "").toLowerCase(java.util.Locale.ROOT);
        if (cleaned.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            return getOrder(UUID.fromString(cleaned), principal);
        }
        if (!cleaned.matches("[0-9a-f]{6,8}")) {
            throw new ApiException(400, "Enter the order number, e.g. 7D63D7F5");
        }
        List<OrderEntity> matches = orderRepository.findByIdPrefix(cleaned + "%", PageRequest.of(0, 2));
        if (matches.isEmpty()) {
            throw new ApiException(404, "No order with number " + cleaned.toUpperCase(java.util.Locale.ROOT));
        }
        if (matches.size() > 1) {
            throw new ApiException(409, "More than one order starts with " + cleaned.toUpperCase(java.util.Locale.ROOT) + "; enter all 8 characters");
        }
        assertOrderAccess(matches.get(0), principal);
        return toResponse(matches.get(0));
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID id, UserPrincipal principal) {
        OrderEntity order = orderRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "Order not found"));
        if (!isGroupParticipant(order, principal)) {
            assertOrderAccess(order, principal);
        }
        return toResponses(List.of(order)).get(0);
    }

    /**
     * Kitchen marks one item ready (or not ready). The first item marked ready moves an accepted order to
     * PREPARING; when every item is ready the order moves to READY. Status changes go through
     * {@link #updateStatus} so their usual side effects and realtime events apply.
     */
    @Transactional
    public OrderResponse setItemReady(UUID orderId, UUID itemId, boolean ready, UserPrincipal principal) {
        kitchenAccess.require(principal, com.restaurantmanager.core.kitchen.KitchenPermission.MANAGE_DISPLAY);
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ApiException(404, "Order not found"));
        assertOrderAccess(order, principal);
        if (order.getStatus() == OrderStatus.HELD) {
            throw new ApiException(409, "This course has not been released to the kitchen yet");
        }
        if (order.getStatus() == OrderStatus.PENDING) {
            throw new ApiException(409, "Accept the order before marking items ready");
        }
        if (order.getStatus() != OrderStatus.CONFIRMED && order.getStatus() != OrderStatus.PREPARING
                && order.getStatus() != OrderStatus.READY) {
            throw new ApiException(409, "Order is already " + order.getStatus().name().toLowerCase().replace('_', ' '));
        }
        List<OrderItemEntity> items = orderItemRepository.findByOrderIdIn(List.of(orderId));
        OrderItemEntity item = items.stream().filter(candidate -> candidate.getId().equals(itemId)).findFirst()
                .orElseThrow(() -> new ApiException(404, "Item not found on this order"));
        boolean wasReady = item.getReadyAt() != null;
        item.setReadyAt(ready ? (item.getReadyAt() == null ? Instant.now() : item.getReadyAt()) : null);
        orderItemRepository.save(item);
        if (wasReady != ready) {
            auditKitchen(principal, order, "item " + item.getId(), wasReady ? "ready" : "not ready", ready ? "ready" : "not ready");
        }

        // The order follows its items: marking items on the display is enough to move it, without kitchen.orders.update.
        OrderStatus status = order.getStatus();
        if (ready && status == OrderStatus.CONFIRMED) {
            moveStatus(orderId, new OrderStatusUpdateRequest(OrderStatus.PREPARING), principal);
            status = OrderStatus.PREPARING;
        }
        boolean allReady = items.stream().allMatch(candidate -> candidate.getReadyAt() != null);
        if (allReady && status == OrderStatus.PREPARING) {
            return moveStatus(orderId, new OrderStatusUpdateRequest(OrderStatus.READY), principal);
        }
        if (status == order.getStatus()) {
            // No status change: still tell kitchen screens to refresh.
            realtimePublisher.publishOrderStatusChanged(orderId, status, status, tableToken(order));
        }
        return getOrder(orderId, principal);
    }

    @Transactional
    public OrderResponse updateStatus(UUID id, OrderStatusUpdateRequest request, UserPrincipal principal) {
        assertMayMoveTo(request.status(), principal);
        return moveStatus(id, request, principal);
    }

    /** The status change itself; callers have already checked the caller may make it. */
    private OrderResponse moveStatus(UUID id, OrderStatusUpdateRequest request, UserPrincipal principal) {
        OrderEntity order = orderRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "Order not found"));
        assertOrderAccess(order, principal);
        if (!isValidTransition(order.getStatus(), request.status(), order.getType())) {
            throw new ApiException(400, "Invalid status transition");
        }
        if (order.getType() == OrderType.PICKUP && order.getStatus() == OrderStatus.PENDING
                && request.status() == OrderStatus.CONFIRMED && !isFullyPaid(order)) {
            throw new ApiException(409, "Pickup orders go to the kitchen once they are paid");
        }
        if (order.getType() == OrderType.PICKUP && order.getStatus() == OrderStatus.READY
                && request.status() == OrderStatus.COMPLETED) {
            assertPickupCodeForHandover(order, request.pickupCode(), principal);
        }
        OrderStatus previous = order.getStatus();
        order.setStatus(request.status());
        if (request.status() == OrderStatus.COMPLETED && order.getType() == OrderType.DINE_IN && order.getServedAt() == null) {
            order.setServedAt(Instant.now());
        }
        OrderEntity saved = orderRepository.save(order);
        endSittingIfFinished(saved);
        realtimePublisher.publishOrderStatusChanged(saved.getId(), previous, saved.getStatus(), tableToken(saved));
        events.publishEvent(new OrderStatusChangedEvent(saved.getId(), previous, saved.getStatus()));
        notifyReadyForPickup(saved, previous);
        pushNotifications.orderStatusChanged(saved, saved.getStatus());
        if (KITCHEN_STATUSES.contains(saved.getStatus())) {
            auditKitchen(principal, saved, "status", previous, saved.getStatus());
        }
        return toResponse(saved);
    }

    @Transactional
    public CancelResult cancelOrder(UUID id, UserPrincipal principal, OrderCancelRequest request) {
        OrderEntity order = orderRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "Order not found"));

        if (principal.role() == Role.CUSTOMER) {
            if (order.getCustomerUserId() == null || !order.getCustomerUserId().equals(principal.userId())) {
                throw new ApiException(403, "You can only cancel your own order");
            }
            if (order.getStatus() != OrderStatus.CANCELLED
                    && !settings.orders(order.getBranch() == null ? null : order.getBranch().getId()).customerCanCancelPending()) {
                throw new ApiException(403, "Orders can't be cancelled in the app. Please call the restaurant.");
            }
        }

        if (order.getStatus() == OrderStatus.CANCELLED) {
            return new CancelResult(false, toResponse(order));
        }
        // A held course has not reached the kitchen: like a new order, it can be cancelled without a manager.
        if (order.getStatus() != OrderStatus.PENDING && order.getStatus() != OrderStatus.HELD) {
            validateOverrideToken(request == null ? null : request.overrideToken(), OverrideActionType.VOID);
        }

        OrderStatus previous = order.getStatus();
        order.setStatus(OrderStatus.CANCELLED);
        order.setCancelReason(request == null ? null : blankToNull(request.reason()));
        if (!hasSuccessfulPayment(order.getId())) {
            pricingService.releaseDiscounts(order);
        }
        inventoryService.restoreForOrder(order, previous);
        OrderEntity saved = orderRepository.save(order);
        endSittingIfFinished(saved);
        realtimePublisher.publishOrderStatusChanged(saved.getId(), previous, saved.getStatus(), tableToken(saved));
        events.publishEvent(new OrderStatusChangedEvent(saved.getId(), previous, saved.getStatus()));
        pushNotifications.orderStatusChanged(saved, OrderStatus.CANCELLED);

        boolean returnBody = previous != OrderStatus.PENDING && previous != OrderStatus.HELD;
        return new CancelResult(returnBody, toResponse(saved));
    }

    /**
     * Pickup is paid before it goes to the kitchen. An unpaid pickup order that is not paid within the window (and has
     * no payment waiting for approval) is cancelled, so its stock and any promo code are released.
     */
    @Transactional
    public int expireUnpaidPickups(int olderThanMinutes) {
        Instant cutoff = Instant.now().minus(Math.max(1, olderThanMinutes), java.time.temporal.ChronoUnit.MINUTES);
        int expired = 0;
        for (OrderEntity order : orderRepository.findByTypeAndStatusAndCreatedAtBefore(OrderType.PICKUP, OrderStatus.PENDING, cutoff)) {
            boolean paymentStarted = !paymentRepository.findByOrderIdAndStatusIn(order.getId(),
                    List.of(PaymentStatus.INITIATED, PaymentStatus.PENDING, PaymentStatus.SUCCESS)).isEmpty();
            if (paymentStarted) {
                continue;
            }
            order.setStatus(OrderStatus.CANCELLED);
            order.setCancelReason("Not paid within " + olderThanMinutes + " minutes");
            pricingService.releaseDiscounts(order);
            inventoryService.restoreForOrder(order, OrderStatus.PENDING);
            OrderEntity saved = orderRepository.save(order);
            realtimePublisher.publishOrderStatusChanged(saved.getId(), OrderStatus.PENDING, OrderStatus.CANCELLED, null);
            pushNotifications.orderStatusChanged(saved, OrderStatus.CANCELLED);
            expired++;
        }
        return expired;
    }

    private boolean isFullyPaid(OrderEntity order) {
        BigDecimal paid = paymentTotalsByOrderIds(List.of(order.getId())).getOrDefault(order.getId(), BigDecimal.ZERO);
        return paid.compareTo(order.getTotal()) >= 0;
    }

    /** Adds or changes the tip before the order is paid. */
    @Transactional
    public OrderResponse updateTip(UUID id, java.math.BigDecimal amount, java.math.BigDecimal percent, UserPrincipal principal) {
        OrderEntity order = orderRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "Order not found"));
        assertOrderAccess(order, principal);
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new ApiException(409, "Order is cancelled");
        }
        boolean paymentStarted = !paymentRepository.findByOrderIdAndStatusIn(order.getId(),
                List.of(PaymentStatus.INITIATED, PaymentStatus.PENDING, PaymentStatus.SUCCESS)).isEmpty();
        if (paymentStarted) {
            throw new ApiException(409, "Tip must be set before payment starts");
        }
        pricingService.setTip(order, amount, percent);
        pricingService.reprice(order);
        return toResponse(orderRepository.save(order));
    }

    /** Price estimate for a cart without creating an order or consuming promo uses / points. */
    @Transactional(readOnly = true)
    public OrderQuoteResponse quote(OrderCreateRequest request, UserPrincipal principal) {
        return quote(request, principal, OrderChannel.resolve(principal, null));
    }

    @Transactional(readOnly = true)
    public OrderQuoteResponse quote(OrderCreateRequest request, UserPrincipal principal, OrderChannel channel) {
        OrderEntity draft = new OrderEntity();
        draft.setType(request.type());
        draft.setChannel(channel);
        if (principal != null && principal.role() == Role.CUSTOMER) {
            draft.setCustomerUserId(principal.userId());
            userRepository.findById(principal.userId())
                    .ifPresent(user -> draft.setCustomerPhone(com.restaurantmanager.core.common.PhoneNormalizer.canonical(user.getPhone())));
        } else if (request.customerPhone() != null) {
            com.restaurantmanager.core.common.PhoneNormalizer.tryNormalize(request.customerPhone()).ifPresent(draft::setCustomerPhone);
        }
        BigDecimal subtotal = BigDecimal.ZERO;
        List<OrderItemEntity> items = new ArrayList<>();
        for (OrderCreateItemRequest itemRequest : request.items()) {
            MenuItemEntity menuItem = menuItemRepository.findById(itemRequest.menuItemId())
                    .orElseThrow(() -> new ApiException(404, "Menu item not found"));
            BigDecimal delta = validateAndResolveModifiers(menuItem, itemRequest.modifierOptionIds()).stream()
                    .map(MenuModifierOptionEntity::getPriceDelta)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            OrderItemEntity item = new OrderItemEntity();
            item.setMenuItem(menuItem);
            item.setPriceSnapshot(menuItem.getPrice().add(delta));
            item.setQuantity(itemRequest.quantity());
            items.add(item);
            subtotal = subtotal.add(item.getPriceSnapshot().multiply(BigDecimal.valueOf(itemRequest.quantity())));
        }
        draft.setSubtotal(subtotal);
        if (request.type() == OrderType.DELIVERY) {
            deliveryService.applyZone(draft, request.deliveryZoneId());
        }
        draft.setBranch(quoteBranch(request, principal, draft.getDeliveryZoneId()));
        if (request.tipAmount() != null && request.tipAmount().signum() > 0) {
            pricingService.setTip(draft, request.tipAmount(), null);
        }
        OrderPricingService.Quote quote = pricingService.quote(draft, items, request.promoCode(), request.loyaltyPointsToRedeem());
        return new OrderQuoteResponse(draft.getSubtotal(), draft.getOfferDiscount(), draft.getPromoCode(), draft.getPromoDiscount(),
                draft.getLoyaltyPointsRedeemed(), draft.getLoyaltyDiscount(), draft.getDeliveryFee(), draft.getServiceCharge(),
                draft.getTaxTotal(), draft.isTaxInclusive(), quote.breakdown().taxLines(), draft.getTipAmount(), draft.totalDiscount(),
                draft.getTotal(), quote.appliedOffers(), quote.offerHints(), draft.getDeliveryFeeWaived());
    }

    /** The branch the order would get (as at order creation), so branch-only offers are quoted correctly. */
    private com.restaurantmanager.core.branch.BranchEntity quoteBranch(OrderCreateRequest request, UserPrincipal principal, UUID deliveryZoneId) {
        if (request.type() == OrderType.DINE_IN) {
            Optional<RestaurantTableEntity> table = request.tableId() != null
                    ? tableRepository.findById(request.tableId())
                    : request.tableToken() == null || request.tableToken().isBlank()
                            ? Optional.empty()
                            : tableRepository.findByQrToken(request.tableToken().trim());
            if (table.isPresent()) {
                return table.get().getBranch();
            }
        } else if (principal != null && principal.role() != Role.CUSTOMER) {
            var staffBranch = userRepository.findById(principal.userId()).map(UserEntity::getBranch).orElse(null);
            if (staffBranch != null) {
                return staffBranch;
            }
        }
        return branchResolver.resolve(request.branchId(), deliveryZoneId).orElse(null);
    }

    public record OrderQuoteResponse(BigDecimal subtotal, BigDecimal offerDiscount, String promoCode, BigDecimal promoDiscount,
                                     int loyaltyPointsRedeemed, BigDecimal loyaltyDiscount, BigDecimal deliveryFee,
                                     BigDecimal serviceCharge, BigDecimal taxTotal, boolean taxInclusive,
                                     List<com.restaurantmanager.core.billing.BillingService.TaxLine> taxLines,
                                     BigDecimal tipAmount, BigDecimal discountTotal, BigDecimal total,
                                     List<com.restaurantmanager.core.promotion.OfferEngine.AppliedOffer> appliedOffers,
                                     List<com.restaurantmanager.core.promotion.OfferEngine.Hint> offerHints,
                                     /** Delivery fee removed by a free-delivery code ({@code deliveryFee} is after it). */
                                     BigDecimal deliveryFeeWaived) {
    }

    /**
     * Finds a pickup order from what the customer shows or says: the pickup code (PK123456) or the order number on
     * the receipt and the order board (AC724F02, with or without "#", any case).
     */
    @Transactional(readOnly = true)
    public OrderResponse findByPickupCode(String input, UserPrincipal principal) {
        String cleaned = input == null ? "" : input.trim().replaceFirst("^#", "");
        if (cleaned.toUpperCase(java.util.Locale.ROOT).matches("PK\\d{6}")) {
            OrderEntity order = orderRepository.findByPickupCode(cleaned.toUpperCase(java.util.Locale.ROOT))
                    .orElseThrow(() -> new ApiException(404, "Pickup code not found"));
            return toResponses(List.of(order)).get(0);
        }
        if (!cleaned.toLowerCase(java.util.Locale.ROOT).matches("[0-9a-f]{6,8}|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new ApiException(400, "Enter the pickup code (PK123456) or the order number (e.g. 7D63D7F5)");
        }
        OrderResponse order = lookupByNumber(cleaned, principal);
        if (order.type() != OrderType.PICKUP) {
            throw new ApiException(409, "Order " + orderNumber(order.id()) + " is a "
                    + (order.type() == OrderType.DELIVERY ? "delivery" : "dine-in") + " order, not a pickup");
        }
        return order;
    }

    @Transactional
    @CacheEvict(cacheNames = {CacheConfig.TABLES, CacheConfig.TABLE_SCAN}, allEntries = true)
    public void closeTable(UUID tableId, UserPrincipal principal) {
        RestaurantTableEntity table = tableRepository.findById(tableId)
                .orElseThrow(() -> new ApiException(404, "Table not found"));
        assertTableAccess(table, principal);
        if (tableHasOutstandingBalance(tableId)) {
            throw new ApiException(409, "Table has outstanding balance. Settle bills or reverse table");
        }
        boolean heldCourses = tableSitting.visibleToGuests(table, orderRepository.findByTableIdOrderByCreatedAtAsc(tableId)).stream()
                .anyMatch(order -> order.getStatus() == OrderStatus.HELD);
        if (heldCourses) {
            throw new ApiException(409, "This table still has courses waiting to be released. Release or cancel them first");
        }
        table.setStatus(TableStatus.AVAILABLE);
        tableRepository.save(table);
        tableSitting.endSitting(table);
        tableSessionService.closeAll(tableId);
    }

    @Transactional
    @CacheEvict(cacheNames = {CacheConfig.TABLES, CacheConfig.TABLE_SCAN}, allEntries = true)
    public void reverseTable(UUID tableId, UserPrincipal principal) {
        RestaurantTableEntity table = tableRepository.findById(tableId)
                .orElseThrow(() -> new ApiException(404, "Table not found"));
        assertTableAccess(table, principal);

        List<OrderEntity> tableOrders = orderRepository.findByTableIdOrderByCreatedAtAsc(tableId);
        Map<UUID, BigDecimal> paidByOrderId = paymentTotalsByOrderIds(tableOrders.stream().map(OrderEntity::getId).toList());
        for (OrderEntity order : tableOrders) {
            if (order.getType() != OrderType.DINE_IN || order.getStatus() == OrderStatus.CANCELLED) {
                continue;
            }
            if (isOrderSettled(order, paidByOrderId.getOrDefault(order.getId(), BigDecimal.ZERO))) {
                continue;
            }
            OrderStatus previous = order.getStatus();
            order.setStatus(OrderStatus.CANCELLED);
            order.setCancelReason("Reversed by manager");
            if (paidByOrderId.getOrDefault(order.getId(), BigDecimal.ZERO).signum() == 0) {
                pricingService.releaseDiscounts(order);
            }
            inventoryService.restoreForOrder(order, previous);
            OrderEntity savedOrder = orderRepository.save(order);
            realtimePublisher.publishOrderStatusChanged(savedOrder.getId(), previous, savedOrder.getStatus(), tableToken(savedOrder));
            events.publishEvent(new OrderStatusChangedEvent(savedOrder.getId(), previous, savedOrder.getStatus()));
        }

        table.setStatus(TableStatus.AVAILABLE);
        tableRepository.save(table);
        tableSitting.endSitting(table);
        tableSessionService.closeAll(tableId);
    }

    @Transactional(readOnly = true)
    public TableBillResponse tableBillByTableId(UUID tableId, UserPrincipal principal) {
        RestaurantTableEntity table = tableRepository.findById(tableId)
                .orElseThrow(() -> new ApiException(404, "Table not found"));
        assertTableAccess(table, principal);
        return toTableBillResponse(table, orderRepository.findByTableIdOrderByCreatedAtAsc(tableId));
    }

    @Transactional(readOnly = true)
    public TableBillResponse tableBillByTableToken(String tableToken) {
        RestaurantTableEntity table = tableRepository.findByQrToken(tableToken)
                .orElseThrow(() -> new ApiException(404, "Table token not found"));
        // Guests only see the current sitting: never what the previous party at this table ordered or paid.
        return toTableBillResponse(table, tableSitting.visibleToGuests(table, orderRepository.findByTable_QrTokenOrderByCreatedAtAsc(tableToken)));
    }

    @Transactional(readOnly = true)
    public List<OrderPublicStatusView> listPublicOrders() {
        // Order board: pickup and delivery orders the kitchen has accepted, until they leave the counter. A pickup
        // leaves when it is collected (COMPLETED), a delivery when the rider takes it (OUT_FOR_DELIVERY). Unpaid
        // pickups are not the kitchen's yet (still PENDING), so they are not shown; dine-in guests are at their table.
        Set<OrderStatus> shown = EnumSet.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING, OrderStatus.READY);
        Set<OrderType> types = EnumSet.of(OrderType.PICKUP, OrderType.DELIVERY);
        return orderRepository.findActiveForPublicDisplay(List.of(OrderStatus.COMPLETED, OrderStatus.CANCELLED,
                        OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED))
                .stream()
                .filter(order -> types.contains(order.getType()) && shown.contains(order.getStatus()))
                .map(order -> new OrderPublicStatusView(
                        orderNumber(order.getId()),
                        order.getType(),
                        order.getStatus(),
                        order.getUpdatedAt()
                ))
                .toList();
    }

    /** A dine-in order finished or was cancelled: if the table now has nothing open, the sitting is over. */
    private void endSittingIfFinished(OrderEntity order) {
        if (order.getType() == OrderType.DINE_IN && order.getTable() != null
                && (order.getStatus() == OrderStatus.COMPLETED || order.getStatus() == OrderStatus.CANCELLED)) {
            orderRepository.flush();
            tableSitting.endSittingIfFinished(order.getTable().getId());
        }
    }

    /** The short number shown on the POS and receipts ("Order #1A2B3C4D"). */
    static String orderNumber(UUID orderId) {
        return orderId.toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public List<PublicOrderTrackingResponse> publicTableTracking(String tableToken) {
        RestaurantTableEntity table = tableRepository.findByQrToken(tableToken)
                .orElseThrow(() -> new ApiException(404, "Table token not found"));
        List<OrderEntity> orders = tableSitting.visibleToGuests(table,
                orderRepository.findByTable_QrTokenOrderByCreatedAtAsc(table.getQrToken()));
        Map<UUID, BigDecimal> paidByOrderId = paymentTotalsByOrderIds(orders.stream().map(OrderEntity::getId).toList());
        return orders.stream()
                .map(order -> new PublicOrderTrackingResponse(
                        order.getId(),
                        table.getNumber(),
                        order.getStatus(),
                        order.getNotes(),
                        order.getCancelReason(),
                        order.getCreatedAt(),
                        order.getUpdatedAt(),
                        order.getTotal(),
                        paidByOrderId.getOrDefault(order.getId(), BigDecimal.ZERO)
                ))
                .toList();
    }

    @Transactional
    public GroupSessionResponse createGroupSession(GroupCreateSessionRequest request, UserPrincipal principal) {
        GroupOrderSessionEntity session = new GroupOrderSessionEntity();
        session.setSessionCode(generateSessionCode());
        session.setHostUserId(principal.userId());
        session.setStatus(GroupSessionStatus.OPEN);
        GroupOrderSessionEntity savedSession = groupOrderSessionRepository.save(session);

        GroupSessionParticipantEntity host = new GroupSessionParticipantEntity();
        host.setSession(savedSession);
        host.setUserId(principal.userId());
        host.setDisplayName(resolveDisplayName(principal.userId(), request == null ? null : request.displayName()));
        GroupSessionParticipantEntity savedHost = groupSessionParticipantRepository.save(host);

        return new GroupSessionResponse(
                savedSession.getId(),
                savedSession.getSessionCode(),
                savedSession.getStatus(),
                savedSession.getHostUserId(),
                savedHost.getId()
        );
    }

    @Transactional
    public GroupJoinResponse joinGroupSession(String code, GroupJoinRequest request, UserPrincipal principal) {
        GroupOrderSessionEntity session = groupOrderSessionRepository.findBySessionCodeIgnoreCase(code)
                .orElseThrow(() -> new ApiException(404, "Group session not found"));
        if (session.getStatus() != GroupSessionStatus.OPEN) {
            throw new ApiException(409, "Group session is not open");
        }

        GroupSessionParticipantEntity participant = groupSessionParticipantRepository
                .findBySessionIdAndUserId(session.getId(), principal.userId())
                .orElseGet(() -> {
                    GroupSessionParticipantEntity p = new GroupSessionParticipantEntity();
                    p.setSession(session);
                    p.setUserId(principal.userId());
                    p.setDisplayName(resolveDisplayName(principal.userId(), request == null ? null : request.displayName()));
                    session.setUpdatedAt(Instant.now());
                    groupOrderSessionRepository.save(session);
                    return groupSessionParticipantRepository.save(p);
                });

        List<GroupParticipantResponse> participants = groupSessionParticipantRepository.findBySessionId(session.getId()).stream()
                .map(this::toParticipantResponse)
                .toList();

        return new GroupJoinResponse(session.getId(), participant.getId(), participants);
    }

    @Transactional
    public GroupViewResponse addGroupItems(String code, GroupAddItemsRequest request, UserPrincipal principal) {
        GroupOrderSessionEntity session = groupOrderSessionRepository.findBySessionCodeIgnoreCase(code)
                .orElseThrow(() -> new ApiException(404, "Group session not found"));
        if (session.getStatus() != GroupSessionStatus.OPEN) {
            throw new ApiException(409, "Group session is not open");
        }

        GroupSessionParticipantEntity participant = groupSessionParticipantRepository.findById(request.participantId())
                .orElseThrow(() -> new ApiException(404, "Participant not found"));
        if (!participant.getSession().getId().equals(session.getId())) {
            throw new ApiException(400, "Participant is not in this session");
        }
        if (!participant.getUserId().equals(principal.userId())) {
            throw new ApiException(403, "You can only add items for yourself");
        }

        for (OrderCreateItemRequest itemRequest : request.items()) {
            MenuItemEntity menuItem = menuItemRepository.findById(itemRequest.menuItemId())
                    .orElseThrow(() -> new ApiException(404, "Menu item not found"));
            if (!menuItem.isAvailable()) {
                throw new ApiException(400, "Menu item is unavailable");
            }

            GroupSessionItemEntity item = new GroupSessionItemEntity();
            item.setSession(session);
            item.setParticipant(participant);
            item.setMenuItem(menuItem);
            item.setQuantity(itemRequest.quantity());
            item.setNotes(blankToNull(itemRequest.notes()));
            item.setModifierOptions(validateAndResolveModifiers(menuItem, itemRequest.modifierOptionIds()));
            groupSessionItemRepository.save(item);
        }

        return groupCartChanged(session, participant.getId());
    }

    /** Changes the quantity or notes of one of your own lines in an open group cart. */
    @Transactional
    public GroupViewResponse updateGroupItem(String code, UUID itemId, GroupUpdateItemRequest request, UserPrincipal principal) {
        GroupOrderSessionEntity session = openGroupSession(code);
        GroupSessionItemEntity item = groupItemInSession(session, itemId);
        if (!item.getParticipant().getUserId().equals(principal.userId())) {
            throw new ApiException(403, "You can only change your own items");
        }
        item.setQuantity(request.quantity());
        item.setNotes(blankToNull(request.notes()));
        item.setUpdatedAt(Instant.now());
        groupSessionItemRepository.save(item);
        return groupCartChanged(session, item.getParticipant().getId());
    }

    /** Removes a line from an open group cart: your own, or anyone's if you are the host. */
    @Transactional
    public GroupViewResponse removeGroupItem(String code, UUID itemId, UserPrincipal principal) {
        GroupOrderSessionEntity session = openGroupSession(code);
        GroupSessionItemEntity item = groupItemInSession(session, itemId);
        boolean owner = item.getParticipant().getUserId().equals(principal.userId());
        boolean host = session.getHostUserId().equals(principal.userId());
        if (!owner && !host) {
            throw new ApiException(403, "You can only remove your own items");
        }
        UUID participantId = item.getParticipant().getId();
        groupSessionItemRepository.delete(item);
        return groupCartChanged(session, participantId);
    }

    /** A participant (not the host) leaves an open session; their items leave the cart with them. */
    @Transactional
    public void leaveGroupSession(String code, UserPrincipal principal) {
        GroupOrderSessionEntity session = openGroupSession(code);
        if (session.getHostUserId().equals(principal.userId())) {
            throw new ApiException(409, "The host cannot leave the group; cancel the session instead");
        }
        GroupSessionParticipantEntity participant = groupSessionParticipantRepository
                .findBySessionIdAndUserId(session.getId(), principal.userId())
                .orElseThrow(() -> new ApiException(404, "You are not in this group session"));
        groupSessionItemRepository.deleteAll(groupSessionItemRepository.findByParticipantId(participant.getId()));
        groupSessionParticipantRepository.delete(participant);
        groupCartChanged(session, participant.getId());
    }

    /** The host (or a manager) cancels an open session. Nothing is ordered. */
    @Transactional
    public GroupViewResponse cancelGroupSession(String code, UserPrincipal principal) {
        GroupOrderSessionEntity session = openGroupSession(code);
        boolean host = session.getHostUserId().equals(principal.userId());
        boolean manager = principal.role() == Role.ADMIN || principal.role() == Role.MANAGER;
        if (!host && !manager) {
            throw new ApiException(403, "Only the host can cancel the group session");
        }
        session.setStatus(GroupSessionStatus.CANCELLED);
        return groupCartChanged(session, null);
    }

    /** Cancels open sessions with no activity (join or cart change) since {@code cutoff}. Returns how many. */
    @Transactional
    public int expireIdleGroupSessions(Instant cutoff) {
        List<GroupOrderSessionEntity> idle = groupOrderSessionRepository.findByStatusAndUpdatedAtBefore(GroupSessionStatus.OPEN, cutoff);
        for (GroupOrderSessionEntity session : idle) {
            session.setStatus(GroupSessionStatus.CANCELLED);
            groupOrderSessionRepository.save(session);
            realtimePublisher.publishGroupCartUpdated(session.getSessionCode(), null, BigDecimal.ZERO);
        }
        return idle.size();
    }

    private GroupOrderSessionEntity openGroupSession(String code) {
        GroupOrderSessionEntity session = groupOrderSessionRepository.findBySessionCodeIgnoreCase(code)
                .orElseThrow(() -> new ApiException(404, "Group session not found"));
        if (session.getStatus() != GroupSessionStatus.OPEN) {
            throw new ApiException(409, "Group session is not open");
        }
        return session;
    }

    private GroupSessionItemEntity groupItemInSession(GroupOrderSessionEntity session, UUID itemId) {
        return groupSessionItemRepository.findById(itemId)
                .filter(item -> item.getSession().getId().equals(session.getId()))
                .orElseThrow(() -> new ApiException(404, "Item not found in this group session"));
    }

    /** Records activity on the session, then tells everyone watching the cart to refresh. */
    private GroupViewResponse groupCartChanged(GroupOrderSessionEntity session, UUID participantId) {
        session.setUpdatedAt(Instant.now());
        groupOrderSessionRepository.save(session);
        GroupViewResponse response = toGroupViewResponse(session);
        realtimePublisher.publishGroupCartUpdated(session.getSessionCode(), participantId, response.groupTotal());
        return response;
    }

    @Transactional(readOnly = true)
    public GroupViewResponse viewGroupSession(String code, UserPrincipal principal) {
        GroupOrderSessionEntity session = groupOrderSessionRepository.findBySessionCodeIgnoreCase(code)
                .orElseThrow(() -> new ApiException(404, "Group session not found"));
        boolean floorStaff = principal.role() == Role.ADMIN || principal.role() == Role.MANAGER || principal.role() == Role.CASHIER;
        boolean member = session.getHostUserId().equals(principal.userId())
                || groupSessionParticipantRepository.findBySessionIdAndUserId(session.getId(), principal.userId()).isPresent();
        if (!floorStaff && !member) {
            throw new ApiException(403, "Join the group session to see its cart");
        }
        return toGroupViewResponse(session);
    }

    @Transactional
    public OrderResponse finalizeGroupOrder(String code, GroupFinalizeRequest request, UserPrincipal principal) {
        GroupOrderSessionEntity session = groupOrderSessionRepository.findBySessionCodeIgnoreCase(code)
                .orElseThrow(() -> new ApiException(404, "Group session not found"));
        if (!session.getHostUserId().equals(principal.userId())) {
            throw new ApiException(403, "Only host can finalize group order");
        }
        if (session.getStatus() != GroupSessionStatus.OPEN) {
            throw new ApiException(409, "Group session is not open");
        }

        List<GroupSessionItemEntity> sessionItems = groupSessionItemRepository.findBySessionId(session.getId());
        if (sessionItems.isEmpty()) {
            throw new ApiException(400, "Group cart is empty");
        }

        OrderCreateRequest createRequest = new OrderCreateRequest(
                request.type(),
                request.tableId(),
                request.tableToken(),
                sessionItems.stream().map(item -> new OrderCreateItemRequest(
                        item.getMenuItem().getId(),
                        item.getQuantity(),
                        item.getNotes(),
                        item.getModifierOptions().stream().map(MenuModifierOptionEntity::getId).toList()
                )).toList(),
                request.deliveryAddress(),
                request.pickupTime(),
                request.estimatedDeliveryTime(),
                session.getId(),
                request.notes(),
                request.promoCode(),
                null,
                request.deliveryZoneId()
        );

        Map<Integer, UUID> participantByIndex = new HashMap<>();
        for (int i = 0; i < sessionItems.size(); i++) {
            participantByIndex.put(i, sessionItems.get(i).getParticipant().getId());
        }

        OrderResponse response = createOrderInternal(createRequest, principal, participantByIndex, null, null, null,
                OrderChannel.resolve(principal, null));
        session.setStatus(GroupSessionStatus.COMPLETED);
        groupOrderSessionRepository.save(session);
        return response;
    }

    private OrderResponse createOrderInternal(OrderCreateRequest request, UserPrincipal principal, Map<Integer, UUID> participantByIndex,
                                              String guestName, String guestPhone, DiningPlacement placement,
                                              OrderChannel channel) {
        OrderEntity order = new OrderEntity();
        order.setType(request.type());
        order.setStatus(placement != null && placement.held() ? OrderStatus.HELD : OrderStatus.PENDING);
        if (placement != null) {
            order.setDiningOrderId(placement.diningOrderId());
            order.setDiningOrderCourseId(placement.diningOrderCourseId());
            order.setKitchenStation(placement.kitchenStation());
            if (!placement.held() && placement.diningOrderCourseId() != null) {
                order.setReleasedAt(Instant.now());
                order.setReleasedBy(placement.releasedBy());
            }
        }
        order.setNotes(blankToNull(request.notes()));
        order.setChannel(channel);
        order.setGuestName(guestName);
        order.setGuestPhone(guestPhone);

        if (principal != null) {
            if (principal.role() == Role.CUSTOMER) {
                order.setCustomerUserId(principal.userId());
                userRepository.findById(principal.userId()).ifPresent(customer -> {
                    order.setCustomerName(customer.getName());
                    order.setCustomerPhone(PhoneNormalizer.canonical(customer.getPhone()));
                });
            } else {
                // POS: the cashier may record who the order is for. The phone is not proven, so the order stays
                // unlinked until the phone's owner verifies it by SMS (CustomerLinkService).
                order.setCustomerName(blankToNull(request.customerName()));
                if (request.customerPhone() != null && !request.customerPhone().isBlank()) {
                    order.setCustomerPhone(PhoneNormalizer.toE164(request.customerPhone()));
                }
                order.setCreatedByUserId(principal.userId());
                if (request.groupSessionId() == null && request.type() != OrderType.DINE_IN) {
                    order.setCustomerUserId(null);
                }
            }
        }

        if (request.groupSessionId() != null) {
            GroupOrderSessionEntity session = groupOrderSessionRepository.findById(request.groupSessionId())
                    .orElseThrow(() -> new ApiException(404, "Group session not found"));
            order.setGroupSession(session);
            if (order.getCustomerUserId() == null) {
                order.setCustomerUserId(session.getHostUserId());
            }
        }

        if (principal != null && principal.role() != Role.CUSTOMER) {
            UserEntity creator = userRepository.findById(principal.userId()).orElse(null);
            if (creator != null && request.type() != OrderType.DINE_IN) {
                order.setBranch(creator.getBranch());
            }
        }
        if (request.type() == OrderType.DELIVERY) {
            if (request.deliveryAddress() == null || request.deliveryAddress().isBlank()) {
                throw new ApiException(400, "deliveryAddress is required for delivery orders");
            }
            order.setDeliveryAddress(request.deliveryAddress().trim());
            order.setEstimatedDeliveryTime(request.estimatedDeliveryTime());
        } else if (request.type() == OrderType.PICKUP) {
            order.setPickupTime(request.pickupTime());
            order.setPickupCode(generatePickupCode());
        } else if (request.type() == OrderType.DINE_IN) {
            RestaurantTableEntity table = resolveTable(request.tableId(), request.tableToken(), principal);
            tableSitting.startSittingIfIdle(table);
            if (table.getStatus() == TableStatus.RESERVED) {
                // The party the table was held for has arrived: the reservation's hold is used up.
                reservationTableHolds.markSeated(table.getId(), Instant.now());
            }
            boolean newlyOccupied = table.getStatus() != TableStatus.OCCUPIED;
            table.setStatus(TableStatus.OCCUPIED);
            tableRepository.save(table);
            if (newlyOccupied) {
                // The table list is cached per user: clear it once this commits so the POS and floor plan stop
                // offering the table as free, and tell open screens to refresh.
                com.restaurantmanager.core.common.AfterCommit.run(this::evictTableCaches);
                tableRealtimePublisher.publishTableStatusChanged(table.getNumber(), TableStatus.OCCUPIED);
            }
            order.setTable(table);
            order.setBranch(table.getBranch());
        }

        BigDecimal subtotal = BigDecimal.ZERO;
        List<OrderItemEntity> items = new ArrayList<>();
        Map<Integer, List<MenuModifierOptionEntity>> modifiersByIndex = new HashMap<>();
        for (int i = 0; i < request.items().size(); i++) {
            OrderCreateItemRequest itemRequest = request.items().get(i);
            MenuItemEntity menuItem = menuItemRepository.findById(itemRequest.menuItemId())
                    .orElseThrow(() -> new ApiException(404, "Menu item not found"));
            if ((principal == null || principal.role() == Role.CUSTOMER) && !menuItem.isAvailable()) {
                throw new ApiException(400, "Menu item is unavailable");
            }
            OrderItemEntity item = new OrderItemEntity();
            item.setMenuItem(menuItem);
            item.setNameSnapshot(menuItem.getName());
            List<MenuModifierOptionEntity> selectedModifiers = validateAndResolveModifiers(menuItem, itemRequest.modifierOptionIds());
            modifiersByIndex.put(i, selectedModifiers);
            BigDecimal modifierDelta = selectedModifiers.stream()
                    .map(MenuModifierOptionEntity::getPriceDelta)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            item.setPriceSnapshot(menuItem.getPrice().add(modifierDelta));
            item.setQuantity(itemRequest.quantity());
            item.setNotes(blankToNull(itemRequest.notes()));
            if (participantByIndex != null) {
                item.setParticipantId(participantByIndex.get(i));
            }
            subtotal = subtotal.add(item.getPriceSnapshot().multiply(BigDecimal.valueOf(itemRequest.quantity())));
            items.add(item);
        }
        order.setSubtotal(subtotal);
        deliveryService.applyZone(order, request.deliveryZoneId());
        if (order.getBranch() == null) {
            // Customer app / guest orders: pick a branch so branch-scoped staff can handle them.
            branchResolver.resolve(request.branchId(), order.getDeliveryZoneId()).ifPresent(order::setBranch);
        }
        if (principal == null || principal.role() == Role.CUSTOMER) {
            enforceCustomerOrderRules(order);
        }
        order.recalculateTotal();
        if (OrderTrackingService.isTrackable(order.getType())) {
            trackingService.assignCode(order);
        }
        OrderEntity saved = orderRepository.save(order);

        for (OrderItemEntity item : items) {
            item.setOrder(saved);
        }
        List<OrderItemEntity> savedItems = orderItemRepository.saveAll(items);

        List<OrderItemModifierEntity> modifierRows = new ArrayList<>();
        for (int i = 0; i < savedItems.size(); i++) {
            OrderItemEntity savedItem = savedItems.get(i);
            List<MenuModifierOptionEntity> options = modifiersByIndex.getOrDefault(i, List.of());
            for (MenuModifierOptionEntity option : options) {
                OrderItemModifierEntity row = new OrderItemModifierEntity();
                row.setOrderItem(savedItem);
                row.setModifierOption(option);
                row.setGroupNameSnapshot(option.getGroup().getName());
                row.setOptionNameSnapshot(option.getName());
                row.setPriceDeltaSnapshot(option.getPriceDelta());
                modifierRows.add(row);
            }
        }
        if (!modifierRows.isEmpty()) {
            orderItemModifierRepository.saveAll(modifierRows);
        }

        inventoryService.deductForOrder(saved, savedItems);
        if (request.tipAmount() != null && request.tipAmount().signum() > 0) {
            pricingService.setTip(saved, request.tipAmount(), null);
        }
        pricingService.applyDiscounts(saved, savedItems, request.promoCode(), request.loyaltyPointsToRedeem());
        saved = orderRepository.save(saved);

        realtimePublisher.publishOrderCreated(saved.getId(), saved.getType(), saved.getStatus(), saved.getTotal(), tableToken(saved));
        if (principal != null && principal.role() == Role.CUSTOMER) {
            sendOrderConfirmation(saved);
        }
        return toResponse(saved);
    }

    /** "Order placed" email (Settings > Email) to a signed-in customer with an email address. */
    private void sendOrderConfirmation(OrderEntity order) {
        String email = userRepository.findById(order.getCustomerUserId()).map(UserEntity::getEmail).orElse(null);
        if (email == null || email.isBlank()) return;
        emails.send(com.restaurantmanager.core.settings.EmailTemplateType.ORDER_CONFIRMATION, email, Map.of(
                "venue", profile.displayName(),
                "customerName", order.getCustomerName() == null ? "there" : order.getCustomerName(),
                "orderNumber", "#" + order.getId().toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT),
                "orderType", order.getType().name().replace('_', ' ').toLowerCase(java.util.Locale.ROOT),
                "total", profile.currency() + " " + order.getTotal().toPlainString(),
                "trackingUrl", publicWebUrl + "/my-orders"));
    }

    private void evictTableCaches() {
        for (String name : List.of(CacheConfig.TABLES, CacheConfig.TABLE_SCAN)) {
            var cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        }
    }

    String tableToken(OrderEntity order) {
        return order.getTable() == null ? null : order.getTable().getQrToken();
    }

    private RestaurantTableEntity resolveTable(UUID tableId, String tableToken, UserPrincipal principal) {
        if (tableId != null) {
            RestaurantTableEntity table = tableRepository.findById(tableId)
                    .orElseThrow(() -> new ApiException(404, "Table not found"));
            assertTableAccess(table, principal);
            return table;
        }
        if (tableToken != null && !tableToken.isBlank()) {
            RestaurantTableEntity table = tableRepository.findByQrToken(tableToken.trim())
                    .orElseThrow(() -> new ApiException(404, "Table token not found"));
            assertTableAccess(table, principal);
            return table;
        }
        throw new ApiException(400, "tableId or tableToken is required for dine-in order");
    }

    public List<MenuModifierOptionEntity> validateAndResolveModifiers(MenuItemEntity menuItem, List<UUID> modifierOptionIds) {
        List<MenuModifierGroupEntity> groups = modifierGroupRepository.findByMenuItem_IdAndActiveTrueOrderByDisplayOrderAsc(menuItem.getId());
        if (groups.isEmpty()) {
            return List.of();
        }

        List<UUID> optionIds = modifierOptionIds == null ? List.of() : modifierOptionIds.stream().distinct().toList();
        if (optionIds.isEmpty()) {
            boolean missingRequired = groups.stream().anyMatch(MenuModifierGroupEntity::isRequired);
            if (missingRequired) {
                throw new ApiException(400, "Required modifiers missing for menu item");
            }
            return List.of();
        }

        List<MenuModifierOptionEntity> options = modifierOptionRepository.findAllById(optionIds);
        if (options.size() != optionIds.size()) {
            throw new ApiException(404, "Modifier option not found");
        }

        Map<UUID, Integer> selectionCountByGroup = new HashMap<>();
        for (MenuModifierOptionEntity option : options) {
            if (!option.isActive() || !option.getGroup().isActive()) {
                throw new ApiException(400, "Modifier option is unavailable");
            }
            if (!option.getGroup().getMenuItem().getId().equals(menuItem.getId())) {
                throw new ApiException(400, "Modifier does not belong to menu item");
            }
            UUID groupId = option.getGroup().getId();
            selectionCountByGroup.put(groupId, selectionCountByGroup.getOrDefault(groupId, 0) + 1);
        }

        for (MenuModifierGroupEntity group : groups) {
            int selectedCount = selectionCountByGroup.getOrDefault(group.getId(), 0);
            if (group.isRequired() && selectedCount == 0) {
                throw new ApiException(400, "Required modifier group missing: " + group.getName());
            }
            if (group.getSelectionType() == ModifierSelectionType.SINGLE && selectedCount > 1) {
                throw new ApiException(400, "Only one option allowed for modifier group: " + group.getName());
            }
            if (group.getMinSelect() != null && selectedCount < group.getMinSelect()) {
                throw new ApiException(400, "Minimum selections not met for group: " + group.getName());
            }
            if (group.getMaxSelect() != null && selectedCount > group.getMaxSelect()) {
                throw new ApiException(400, "Too many selections for group: " + group.getName());
            }
        }
        return options;
    }

    @Transactional(readOnly = true)
    public boolean tableHasOutstandingBalance(UUID tableId) {
        List<OrderEntity> tableOrders = orderRepository.findByTableIdOrderByCreatedAtAsc(tableId);
        Map<UUID, BigDecimal> paidByOrderId = paymentTotalsByOrderIds(tableOrders.stream().map(OrderEntity::getId).toList());
        for (OrderEntity order : tableOrders) {
            if (order.getType() != OrderType.DINE_IN || order.getStatus() == OrderStatus.CANCELLED) {
                continue;
            }
            if (!isOrderSettled(order, paidByOrderId.getOrDefault(order.getId(), BigDecimal.ZERO))) {
                return true;
            }
        }
        return false;
    }

    private boolean isOrderSettled(OrderEntity order) {
        BigDecimal paid = paymentTotalsByOrderIds(List.of(order.getId())).getOrDefault(order.getId(), BigDecimal.ZERO);
        return isOrderSettled(order, paid);
    }

    private boolean hasSuccessfulPayment(UUID orderId) {
        return !paymentRepository.findByOrderIdAndStatus(orderId, PaymentStatus.SUCCESS).isEmpty();
    }

    private boolean isOrderSettled(OrderEntity order, BigDecimal paidTotal) {
        return order.isWrittenOff() || paidTotal.compareTo(order.getTotal()) >= 0;
    }

    private Map<UUID, BigDecimal> paymentTotalsByOrderIds(List<UUID> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, BigDecimal> totals = new HashMap<>();
        paymentRepository.findByOrderIdInAndStatus(orderIds, PaymentStatus.SUCCESS).forEach(payment ->
                totals.merge(payment.getOrder().getId(), payment.getAmount(), BigDecimal::add));
        return totals;
    }

    private TableBillResponse toTableBillResponse(RestaurantTableEntity table, List<OrderEntity> orders) {
        BigDecimal totalOrdered = BigDecimal.ZERO;
        BigDecimal totalPaid = BigDecimal.ZERO;
        int activeOrders = 0;
        Map<UUID, BigDecimal> paidByOrderId = paymentTotalsByOrderIds(orders.stream().map(OrderEntity::getId).toList());

        for (OrderEntity order : orders) {
            if (order.getType() != OrderType.DINE_IN || order.getStatus() == OrderStatus.CANCELLED || order.isWrittenOff()) {
                continue;
            }
            activeOrders++;
            totalOrdered = totalOrdered.add(order.getTotal());
            BigDecimal orderPaid = paidByOrderId.getOrDefault(order.getId(), BigDecimal.ZERO);
            totalPaid = totalPaid.add(orderPaid);
        }

        BigDecimal outstanding = totalOrdered.subtract(totalPaid);
        if (outstanding.signum() < 0) {
            outstanding = BigDecimal.ZERO;
        }

        return new TableBillResponse(
                table.getId(),
                table.getNumber(),
                table.getStatus(),
                activeOrders,
                totalOrdered,
                totalPaid,
                outstanding
        );
    }

    private void validateOverrideToken(String overrideToken, OverrideActionType expectedAction) {
        if (overrideToken == null || overrideToken.isBlank()) {
            throw new ApiException(403, "Override token required");
        }

        Claims claims;
        try {
            claims = jwtService.parse(overrideToken);
        } catch (ExpiredJwtException ex) {
            throw new ApiException(401, "Override token expired");
        }

        if (jwtService.tokenType(claims) != TokenType.OVERRIDE) {
            throw new ApiException(401, "Invalid override token");
        }
        if (jwtService.actionType(claims) != expectedAction) {
            throw new ApiException(403, "Override token not valid for this action");
        }
    }

    private boolean isValidTransition(OrderStatus previous, OrderStatus next, OrderType orderType) {
        return switch (previous) {
            case PENDING -> next == OrderStatus.CONFIRMED || next == OrderStatus.CANCELLED;
            // A held course goes to the kitchen only through a course release (DiningService), never a status update.
            case HELD -> next == OrderStatus.CANCELLED;
            case CONFIRMED -> next == OrderStatus.PREPARING || next == OrderStatus.CANCELLED;
            case PREPARING -> next == OrderStatus.READY;
            case READY -> next == OrderStatus.COMPLETED
                    || (orderType == OrderType.DELIVERY && next == OrderStatus.OUT_FOR_DELIVERY);
            case OUT_FOR_DELIVERY -> next == OrderStatus.DELIVERED;
            case DELIVERED -> next == OrderStatus.COMPLETED;
            default -> false;
        };
    }

    /** For {@code OrderEditService}: the same response every order endpoint returns. */
    public OrderResponse toResponseForEdit(OrderEntity order) {
        return toResponse(order);
    }

    /** For {@code OrderEditService}: staff see orders of their branch (and branchless ones); customers their own. */
    public void assertOrderAccessForEdit(OrderEntity order, UserPrincipal principal) {
        assertOrderAccess(order, principal);
    }

    public String tableTokenOf(OrderEntity order) {
        return tableToken(order);
    }

    OrderResponse toResponse(OrderEntity order) {
        return toResponses(List.of(order)).get(0);
    }

    private List<OrderResponse> toResponses(List<OrderEntity> orders) {
        if (orders.isEmpty()) {
            return List.of();
        }

        List<UUID> orderIds = orders.stream().map(OrderEntity::getId).toList();
        List<OrderItemEntity> allItems = orderItemRepository.findByOrderIdIn(orderIds);
        Map<UUID, List<com.restaurantmanager.core.billing.BillingService.TaxLine>> taxLinesByOrder = pricingService.taxLines(orderIds);
        Map<UUID, List<OrderItemEntity>> itemsByOrderId = new HashMap<>();
        for (OrderItemEntity item : allItems) {
            itemsByOrderId.computeIfAbsent(item.getOrder().getId(), ignored -> new ArrayList<>()).add(item);
        }

        List<UUID> itemIds = allItems.stream().map(OrderItemEntity::getId).toList();
        Map<UUID, List<OrderItemModifierResponse>> modifiersByItemId = new HashMap<>();
        if (!itemIds.isEmpty()) {
            orderItemModifierRepository.findByOrderItem_IdInOrderByCreatedAtAsc(itemIds).forEach(modifier -> {
                List<OrderItemModifierResponse> bucket = modifiersByItemId.computeIfAbsent(
                        modifier.getOrderItem().getId(), ignored -> new ArrayList<>());
                bucket.add(new OrderItemModifierResponse(
                        modifier.getId(),
                        modifier.getGroupNameSnapshot(),
                        modifier.getOptionNameSnapshot(),
                        modifier.getPriceDeltaSnapshot()
                ));
            });
        }

        return orders.stream().map(order -> {
            List<OrderItemResponse> itemResponses = itemsByOrderId.getOrDefault(order.getId(), List.of()).stream()
                    .map(item -> new OrderItemResponse(
                            item.getId(),
                            item.getMenuItem().getId(),
                            item.getParticipantId(),
                            item.getNameSnapshot(),
                            item.getPriceSnapshot(),
                            item.getQuantity(),
                            item.getNotes(),
                            modifiersByItemId.getOrDefault(item.getId(), List.of()),
                            item.getReadyAt()
                    ))
                    .toList();

            return new OrderResponse(
                    order.getId(),
                    order.getCustomerUserId(),
                    order.getType(),
                    order.getStatus(),
                    order.getBranch() == null ? null : order.getBranch().getId(),
                    order.getBranch() == null ? null : order.getBranch().getName(),
                    order.getTable() == null ? null : order.getTable().getId(),
                    order.getTable() == null ? null : order.getTable().getNumber(),
                    order.getDeliveryAddress(),
                    order.getPickupTime(),
                    order.getPickupCode(),
                    order.getEstimatedDeliveryTime(),
                    order.getGroupSession() == null ? null : order.getGroupSession().getId(),
                    order.getNotes(),
                    order.getCancelReason(),
                    order.getSubtotal(),
                    order.getTotal(),
                    order.getCreatedAt(),
                    itemResponses,
                    order.getPromoCode(),
                    order.getPromoDiscount(),
                    order.getOfferDiscount(),
                    order.getLoyaltyPointsRedeemed(),
                    order.getLoyaltyDiscount(),
                    order.getManualDiscount(),
                    order.getDeliveryFee(),
                    order.totalDiscount(),
                    order.getVoidedAt(),
                    order.getDeliveryZoneId(),
                    order.getRiderUserId(),
                    order.getServiceCharge(),
                    order.getTaxTotal(),
                    order.isTaxInclusive(),
                    order.getTipAmount(),
                    taxLinesByOrder.getOrDefault(order.getId(), List.of()),
                    order.getGuestName(),
                    order.getGuestPhone(),
                    order.getDiningOrderId(),
                    order.getDiningOrderCourseId(),
                    order.getKitchenStation(),
                    order.getCustomerName(),
                    order.getCustomerPhone(),
                    order.getChannel(),
                    trackingService == null ? null : trackingService.codeOf(order),
                    order.getDeliveryFeeWaived(),
                    order.getEditVersion()
            );
        }).toList();
    }

    private GroupViewResponse toGroupViewResponse(GroupOrderSessionEntity session) {
        List<GroupSessionParticipantEntity> participants = groupSessionParticipantRepository.findBySessionId(session.getId());
        List<GroupSessionItemEntity> allItems = groupSessionItemRepository.findBySessionId(session.getId());

        Map<UUID, List<GroupSessionItemEntity>> itemsByParticipant = new HashMap<>();
        for (GroupSessionItemEntity item : allItems) {
            itemsByParticipant.computeIfAbsent(item.getParticipant().getId(), key -> new ArrayList<>()).add(item);
        }

        List<GroupParticipantCartResponse> participantResponses = participants.stream()
                .map(participant -> {
                    List<GroupSessionItemEntity> participantItems = itemsByParticipant.getOrDefault(participant.getId(), List.of());
                    List<GroupCartItemResponse> itemResponses = participantItems.stream()
                            .map(item -> new GroupCartItemResponse(
                                    item.getId(),
                                    item.getMenuItem().getId(),
                                    item.getMenuItem().getName(),
                                    groupItemUnitPrice(item),
                                    item.getQuantity(),
                                    item.getNotes(),
                                    item.getModifierOptions().stream()
                                            .map(option -> new OrderItemModifierResponse(
                                                    option.getId(),
                                                    option.getGroup().getName(),
                                                    option.getName(),
                                                    option.getPriceDelta()))
                                            .toList()
                            ))
                            .toList();
                    BigDecimal subtotal = participantItems.stream()
                            .map(item -> groupItemUnitPrice(item).multiply(BigDecimal.valueOf(item.getQuantity())))
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    return new GroupParticipantCartResponse(
                            participant.getId(),
                            participant.getUserId(),
                            participant.getDisplayName(),
                            subtotal,
                            itemResponses
                    );
                })
                .toList();

        BigDecimal groupTotal = participantResponses.stream()
                .map(GroupParticipantCartResponse::subtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new GroupViewResponse(
                session.getId(),
                session.getSessionCode(),
                session.getStatus(),
                groupTotal,
                participantResponses,
                orderRepository.findFirstByGroupSession_IdOrderByCreatedAtDesc(session.getId()).map(OrderEntity::getId).orElse(null),
                session.getHostUserId()
        );
    }

    private BigDecimal groupItemUnitPrice(GroupSessionItemEntity item) {
        return item.getModifierOptions().stream()
                .map(MenuModifierOptionEntity::getPriceDelta)
                .reduce(item.getMenuItem().getPrice(), BigDecimal::add);
    }

    private GroupParticipantResponse toParticipantResponse(GroupSessionParticipantEntity participant) {
        return new GroupParticipantResponse(participant.getId(), participant.getUserId(), participant.getDisplayName());
    }

    /**
     * Customers who joined the group session an order came from may view it (to see and pay their share of a
     * split bill), but only the customer who placed it may change or cancel it.
     */
    private boolean isGroupParticipant(OrderEntity order, UserPrincipal principal) {
        return principal != null
                && principal.role() == Role.CUSTOMER
                && order.getGroupSession() != null
                && groupSessionParticipantRepository
                        .findBySessionIdAndUserId(order.getGroupSession().getId(), principal.userId())
                        .isPresent();
    }

    /** The kitchen's steps of an order. Everything else (accepting, completing, delivering) stays front of house. */
    static final java.util.Set<OrderStatus> KITCHEN_STATUSES = java.util.EnumSet.of(OrderStatus.PREPARING, OrderStatus.READY);

    /**
     * Starting preparation and marking an order ready are kitchen work (kitchen.orders.update): a cashier cannot do them
     * unless an administrator grants it. Anyone else (chefs, or staff granted kitchen work) only moves orders through the kitchen's steps.
     */
    private void assertMayMoveTo(OrderStatus target, UserPrincipal principal) {
        if (principal == null || principal.role() == Role.CUSTOMER) {
            return;
        }
        boolean frontOfHouse = principal.role() == Role.ADMIN || principal.role() == Role.MANAGER || principal.role() == Role.CASHIER;
        if (KITCHEN_STATUSES.contains(target) || (!frontOfHouse && target == OrderStatus.CONFIRMED)) {
            // the kitchen may also accept a new ticket from its display
            kitchenAccess.require(principal, com.restaurantmanager.core.kitchen.KitchenPermission.UPDATE_ORDERS);
        } else if (!frontOfHouse) {
            throw new ApiException(403, "The kitchen accepts, starts and readies orders; serving and handing over is the front of house's job");
        }
    }

    private com.restaurantmanager.core.kitchen.KitchenAccessService kitchenAccess;
    private com.restaurantmanager.core.store.common.StoreAuditService kitchenAudit;

    @org.springframework.beans.factory.annotation.Autowired
    void setKitchenAccess(com.restaurantmanager.core.kitchen.KitchenAccessService kitchenAccess,
                          com.restaurantmanager.core.store.common.StoreAuditService kitchenAudit) {
        this.kitchenAccess = kitchenAccess;
        this.kitchenAudit = kitchenAudit;
    }

    /** Audit trail of the kitchen's work on an order (status steps and single items). */
    private void auditKitchen(UserPrincipal principal, OrderEntity order, String change, Object before, Object after) {
        if (principal == null || kitchenAudit == null) {
            return;
        }
        java.util.Map<String, Object> meta = new java.util.LinkedHashMap<>();
        meta.put("change", change);
        meta.put("before", before == null ? null : before.toString());
        meta.put("after", after == null ? null : after.toString());
        meta.put("role", principal.role().name());
        kitchenAudit.log(principal.userId(), com.restaurantmanager.core.common.AuditAction.KITCHEN_ORDER_UPDATED, "Order", order.getId(), meta);
    }

    void assertOrderAccess(OrderEntity order, UserPrincipal principal) {
        if (principal.role() == Role.CUSTOMER) {
            if (order.getCustomerUserId() == null || !order.getCustomerUserId().equals(principal.userId())) {
                throw new ApiException(403, "Forbidden");
            }
            return;
        }
        // Orders without a branch are a shared queue that any branch's staff may handle.
        if (isBranchScopedStaff(principal) && order.getBranch() != null
                && !principal.branchId().equals(order.getBranch().getId())) {
            throw new ApiException(403, "Forbidden");
        }
    }

    private void assertTableAccess(RestaurantTableEntity table, UserPrincipal principal) {
        if (!isBranchScopedStaff(principal)) {
            return;
        }
        UUID branchId = principal.branchId();
        if (table.getBranch() == null || !branchId.equals(table.getBranch().getId())) {
            throw new ApiException(403, "Forbidden");
        }
    }

    private boolean isBranchScopedStaff(UserPrincipal principal) {
        return principal != null
                && (principal.role() == Role.MANAGER || principal.role() == Role.CASHIER || principal.role() == Role.CHEF)
                && principal.branchId() != null;
    }

    /**
     * Handing over a pickup needs the code the customer shows: the order number is on the public board, so it
     * alone must not be enough to collect someone's food. Admins and managers may override (customer lost the code).
     */
    private void assertPickupCodeForHandover(OrderEntity order, String pickupCode, UserPrincipal principal) {
        if (pickupCode == null || pickupCode.isBlank()) {
            if (principal.role() == Role.ADMIN || principal.role() == Role.MANAGER) {
                log.info("Pickup order {} handed over without a pickup code by {} ({})",
                        order.getId(), principal.userId(), principal.role());
                return;
            }
            throw new ApiException(400, "Ask the customer for their pickup code to hand this order over");
        }
        String entered = pickupCode.trim().replaceFirst("^#", "").toUpperCase(java.util.Locale.ROOT);
        if (!entered.equals(order.getPickupCode())) {
            throw new ApiException(409, "That pickup code does not match this order");
        }
    }

    private void notifyReadyForPickup(OrderEntity order, OrderStatus previous) {
        if (order.getType() != OrderType.PICKUP || order.getStatus() != OrderStatus.READY || previous == OrderStatus.READY) {
            return;
        }
        resolveCustomerPhone(order).ifPresent(phone -> whatsAppService.sendStatusUpdate(phone, "READY for pickup"));
    }

    private Optional<String> resolveCustomerPhone(OrderEntity order) {
        if (order.getCustomerUserId() == null) {
            return Optional.empty();
        }
        return userRepository.findById(order.getCustomerUserId())
                .map(UserEntity::getPhone)
                .filter(phone -> phone != null && !phone.isBlank());
    }

    private String generatePickupCode() {
        String code;
        do {
            code = "PK%06d".formatted(SECURE_RANDOM.nextInt(1_000_000));
        } while (orderRepository.findByPickupCode(code).isPresent());
        return code;
    }

    private String generateSessionCode() {
        String code;
        do {
            code = "GRP-%04d".formatted(1000 + SECURE_RANDOM.nextInt(9000));
        } while (groupOrderSessionRepository.findBySessionCodeIgnoreCase(code).isPresent());
        return code;
    }

    private String resolveDisplayName(UUID userId, String requested) {
        if (requested != null && !requested.isBlank()) {
            return requested.trim();
        }
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(401, "User not found"));
        return user.getName();
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    public record CancelResult(boolean returnBody, OrderResponse order) {
    }
}
