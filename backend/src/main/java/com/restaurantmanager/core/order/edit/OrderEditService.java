package com.restaurantmanager.core.order.edit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.OverrideActionType;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.common.TokenType;
import com.restaurantmanager.core.inventory.InventoryService;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.menu.MenuItemRepository;
import com.restaurantmanager.core.menu.MenuModifierOptionEntity;
import com.restaurantmanager.core.order.OrderEntity;
import com.restaurantmanager.core.order.OrderItemEntity;
import com.restaurantmanager.core.order.OrderItemModifierEntity;
import com.restaurantmanager.core.order.OrderItemModifierRepository;
import com.restaurantmanager.core.order.OrderItemRepository;
import com.restaurantmanager.core.order.OrderPricingService;
import com.restaurantmanager.core.order.OrderRealtimePublisher;
import com.restaurantmanager.core.order.OrderRepository;
import com.restaurantmanager.core.order.OrderService;
import com.restaurantmanager.core.order.OrderStatus;
import com.restaurantmanager.core.payment.PaymentEntity;
import com.restaurantmanager.core.payment.PaymentMethod;
import com.restaurantmanager.core.payment.PaymentRepository;
import com.restaurantmanager.core.payment.PaymentService;
import com.restaurantmanager.core.payment.PaymentStatus;
import com.restaurantmanager.core.payment.split.PaymentSplitRepository;
import com.restaurantmanager.core.security.JwtService;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Changes the items of a placed order. Everything money-related is recomputed by the server with the same code as a
 * new order: offers, the promo code (re-checked; its use is kept), loyalty points, service charge, taxes and total.
 * Stock moves by the difference only. If the order was paid and now costs less, the difference is refunded through
 * the normal refund workflow; if it costs more, the rest is simply owed. Every edit is versioned, recorded in
 * {@code order_modifications} with before/after snapshots, and audited.
 *
 * <p>A preview runs the same steps in a transaction that is rolled back, so the totals shown before saving are
 * exactly what saving would produce.
 */
@Service
public class OrderEditService {
    private static final Set<OrderStatus> EDITABLE = Set.of(OrderStatus.PENDING, OrderStatus.CONFIRMED, OrderStatus.PREPARING);

    private final OrderRepository orderRepository;
    private final OrderItemRepository itemRepository;
    private final OrderItemModifierRepository modifierRepository;
    private final MenuItemRepository menuItemRepository;
    private final OrderService orderService;
    private final OrderPricingService pricingService;
    private final InventoryService inventoryService;
    private final PaymentRepository paymentRepository;
    private final PaymentService paymentService;
    private final PaymentSplitRepository splitRepository;
    private final OrderModificationRepository modificationRepository;
    private final OrderRealtimePublisher realtimePublisher;
    private final AuditService auditService;
    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final ObjectMapper objectMapper;

    public OrderEditService(OrderRepository orderRepository, OrderItemRepository itemRepository,
                            OrderItemModifierRepository modifierRepository, MenuItemRepository menuItemRepository,
                            OrderService orderService, OrderPricingService pricingService, InventoryService inventoryService,
                            PaymentRepository paymentRepository, PaymentService paymentService,
                            PaymentSplitRepository splitRepository, OrderModificationRepository modificationRepository,
                            OrderRealtimePublisher realtimePublisher, AuditService auditService, UserRepository userRepository,
                            JwtService jwtService, ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.itemRepository = itemRepository;
        this.modifierRepository = modifierRepository;
        this.menuItemRepository = menuItemRepository;
        this.orderService = orderService;
        this.pricingService = pricingService;
        this.inventoryService = inventoryService;
        this.paymentRepository = paymentRepository;
        this.paymentService = paymentService;
        this.splitRepository = splitRepository;
        this.modificationRepository = modificationRepository;
        this.realtimePublisher = realtimePublisher;
        this.auditService = auditService;
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.objectMapper = objectMapper;
    }

    /** What saving this edit would do. Nothing is kept. */
    @Transactional
    public OrderEditResult preview(UUID orderId, OrderEditRequest request, UserPrincipal principal) {
        OrderEditResult result = apply(orderId, request, principal, true);
        TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        return result;
    }

    @Transactional
    public OrderEditResult edit(UUID orderId, OrderEditRequest request, UserPrincipal principal) {
        return apply(orderId, request, principal, false);
    }

    public record ModificationView(UUID id, int editVersion, UUID actorId, String actorName, UUID approvedBy, String reason,
                                   /** What changed, in kitchen words (see {@link OrderChangeSummary}). */
                                   String summary,
                                   BigDecimal totalBefore, BigDecimal totalAfter, BigDecimal refunded,
                                   com.fasterxml.jackson.databind.JsonNode before, com.fasterxml.jackson.databind.JsonNode after,
                                   java.time.Instant at) {
    }

    @Transactional(readOnly = true)
    public List<ModificationView> history(UUID orderId, UserPrincipal principal) {
        OrderEntity order = orderRepository.findById(orderId).orElseThrow(() -> new ApiException(404, "Order not found"));
        orderService.assertOrderAccessForEdit(order, principal);
        return modificationRepository.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .map(m -> new ModificationView(m.getId(), m.getEditVersion(), m.getActorId(),
                        m.getActorId() == null ? null : userRepository.findById(m.getActorId()).map(u -> u.getName()).orElse(null),
                        m.getApprovedBy(), m.getReason(), summaryOf(m), m.getTotalBefore(), m.getTotalAfter(), m.getRefundedAmount(),
                        read(m.getBeforeSnapshot()), read(m.getAfterSnapshot()), m.getCreatedAt()))
                .toList();
    }

    /** The latest edit of an order, for the kitchen (screen and ticket). */
    public record LatestChange(int editVersion, java.time.Instant at, String summary) {
    }

    @Transactional(readOnly = true)
    public java.util.Optional<LatestChange> latestChange(UUID orderId) {
        return modificationRepository.findFirstByOrderIdOrderByEditVersionDesc(orderId).map(this::latest);
    }

    /** Latest edit per order, for the orders that have been edited. */
    @Transactional(readOnly = true)
    public Map<UUID, LatestChange> latestChanges(java.util.Collection<UUID> orderIds) {
        Map<UUID, LatestChange> latest = new HashMap<>();
        if (orderIds.isEmpty()) {
            return latest;
        }
        for (OrderModificationEntity m : modificationRepository.findByOrderIdInOrderByEditVersionDesc(orderIds)) {
            latest.putIfAbsent(m.getOrderId(), latest(m));
        }
        return latest;
    }

    private LatestChange latest(OrderModificationEntity m) {
        return new LatestChange(m.getEditVersion(), m.getCreatedAt(), summaryOf(m));
    }

    private String summaryOf(OrderModificationEntity m) {
        return OrderChangeSummary.text(OrderChangeSummary.describe(read(m.getBeforeSnapshot()), read(m.getAfterSnapshot())));
    }

    // ---------------------------------------------------------------------------------------------------------

    private OrderEditResult apply(UUID orderId, OrderEditRequest request, UserPrincipal principal, boolean preview) {
        OrderEntity order = orderRepository.lockById(orderId).orElseThrow(() -> new ApiException(404, "Order not found"));
        orderService.assertOrderAccessForEdit(order, principal);
        assertEditable(order, request, principal);

        List<OrderItemEntity> current = new ArrayList<>(itemRepository.findByOrderId(order.getId()));
        current.sort(Comparator.comparing(OrderItemEntity::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())));
        Map<UUID, List<OrderItemModifierEntity>> modifiersBefore = modifiersOf(current);
        ObjectNode before = snapshot(order, current, modifiersBefore);
        BigDecimal totalBefore = order.getTotal();

        // --- items ---------------------------------------------------------------------------------------------
        Map<UUID, OrderItemEntity> byId = new HashMap<>();
        current.forEach(item -> byId.put(item.getId(), item));
        Set<UUID> kept = new HashSet<>();
        boolean reduced = false;
        boolean changed = false;
        List<OrderItemEntity> after = new ArrayList<>();
        List<OrderItemEntity> added = new ArrayList<>();
        Map<OrderItemEntity, List<MenuModifierOptionEntity>> addedOptions = new HashMap<>();
        for (OrderEditRequest.Line line : request.items()) {
            if (line.itemId() != null) {
                OrderItemEntity item = byId.get(line.itemId());
                if (item == null || !kept.add(line.itemId())) {
                    throw new ApiException(400, "An item on this edit is not on the order (it may have been removed already)");
                }
                if (!item.getMenuItem().getId().equals(line.menuItemId())) {
                    throw new ApiException(400, "To change a dish, remove it and add the new one");
                }
                if (line.quantity() < item.getQuantity()) {
                    reduced = true;
                }
                String notes = blankToNull(line.notes());
                if (line.quantity() != item.getQuantity() || !java.util.Objects.equals(notes, item.getNotes())) {
                    changed = true;
                }
                item.setQuantity(line.quantity());
                item.setNotes(notes);
                after.add(item);
            } else {
                MenuItemEntity menuItem = menuItemRepository.findById(line.menuItemId())
                        .orElseThrow(() -> new ApiException(404, "Menu item not found"));
                if (!menuItem.isAvailable() || !menuItem.isActive()) {
                    throw new ApiException(400, menuItem.getName() + " is not available");
                }
                List<MenuModifierOptionEntity> options = orderService.validateAndResolveModifiers(menuItem, line.modifierOptionIds());
                BigDecimal delta = options.stream().map(MenuModifierOptionEntity::getPriceDelta).reduce(BigDecimal.ZERO, BigDecimal::add);
                OrderItemEntity item = new OrderItemEntity();
                item.setOrder(order);
                item.setMenuItem(menuItem);
                item.setNameSnapshot(menuItem.getName());
                item.setPriceSnapshot(menuItem.getPrice().add(delta)); // added today: today's price
                item.setQuantity(line.quantity());
                item.setNotes(blankToNull(line.notes()));
                added.add(item);
                addedOptions.put(item, options);
                after.add(item);
                changed = true;
            }
        }
        List<OrderItemEntity> removed = current.stream().filter(item -> !kept.contains(item.getId())).toList();
        if (!removed.isEmpty()) {
            reduced = true;
            changed = true;
        }
        boolean dropPromo = request.removePromoOrFalse() && order.getPromoCode() != null;
        if (!changed && !dropPromo) {
            throw new ApiException(400, "Nothing was changed");
        }

        // --- approval ------------------------------------------------------------------------------------------
        boolean approvalForItems = principal.role() == Role.CASHIER
                && (order.getStatus() == OrderStatus.PREPARING || (reduced && order.getStatus() != OrderStatus.PENDING));
        UUID approver = null;
        if (approvalForItems && !preview) {
            approver = requireOverride(request.overrideToken());
        }

        // --- persist lines -------------------------------------------------------------------------------------
        for (OrderItemEntity item : removed) {
            modifierRepository.deleteAll(modifiersBefore.getOrDefault(item.getId(), List.of()));
            itemRepository.delete(item);
        }
        itemRepository.flush();
        List<OrderItemEntity> savedAdded = itemRepository.saveAll(added);
        List<OrderItemModifierEntity> rows = new ArrayList<>();
        for (int i = 0; i < added.size(); i++) {
            for (MenuModifierOptionEntity option : addedOptions.get(added.get(i))) {
                OrderItemModifierEntity row = new OrderItemModifierEntity();
                row.setOrderItem(savedAdded.get(i));
                row.setModifierOption(option);
                row.setGroupNameSnapshot(option.getGroup().getName());
                row.setOptionNameSnapshot(option.getName());
                row.setPriceDeltaSnapshot(option.getPriceDelta());
                rows.add(row);
            }
        }
        modifierRepository.saveAll(rows);
        itemRepository.saveAll(after.stream().filter(item -> !added.contains(item)).toList());
        itemRepository.flush();

        // --- price again, exactly like a new order ------------------------------------------------------------
        String promo = dropPromo ? null : order.getPromoCode();
        int points = order.getLoyaltyPointsRedeemed();
        pricingService.releaseDiscounts(order);
        // Releasing (and later re-using) a promo code runs bulk updates that clear the persistence context, so the
        // order and its lines are read again before they are priced.
        order = orderRepository.findById(orderId).orElseThrow();
        List<OrderItemEntity> items = itemRepository.findByOrderId(orderId);
        resetPricing(order);
        order.setSubtotal(items.stream()
                .map(item -> item.getPriceSnapshot().multiply(BigDecimal.valueOf(item.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        try {
            pricingService.applyDiscounts(order, items, promo, points);
        } catch (ApiException ex) {
            if (promo != null && ex.getStatus() == 400) {
                throw new ApiException(409, "Promo code " + promo + " no longer applies to this order: " + ex.getMessage()
                        + ". Remove the promo code to save the change.");
            }
            throw ex;
        }
        order.recalculateTotal();
        order = orderRepository.saveAndFlush(order);
        items = itemRepository.findByOrderId(orderId);

        // --- stock ---------------------------------------------------------------------------------------------
        inventoryService.adjustForEdit(order, items);

        // --- money already taken -------------------------------------------------------------------------------
        BigDecimal paid = netPaid(order.getId());
        BigDecimal refund = paid.subtract(order.getTotal()).max(BigDecimal.ZERO);
        boolean approvalForRefund = principal.role() == Role.CASHIER && refund.signum() > 0;
        boolean needsApproval = approvalForItems || approvalForRefund;
        BigDecimal refunded = BigDecimal.ZERO;
        if (!preview && refund.signum() > 0) {
            if (approver == null && approvalForRefund) {
                approver = requireOverride(request.overrideToken());
            }
            refunded = refundDifference(order, refund, principal.userId(), approver == null ? principal.userId() : approver,
                    blankToNull(request.reason()));
            paid = paid.subtract(refunded);
        }

        order.setEditVersion(order.getEditVersion() + 1);
        OrderEntity saved = orderRepository.saveAndFlush(order);
        BigDecimal balanceDue = saved.getTotal().subtract(paid).max(BigDecimal.ZERO);

        if (!preview) {
            OrderModificationEntity modification = new OrderModificationEntity();
            modification.setOrderId(saved.getId());
            modification.setEditVersion(saved.getEditVersion());
            modification.setActorId(principal.userId());
            modification.setApprovedBy(approver);
            modification.setReason(blankToNull(request.reason()));
            modification.setBeforeSnapshot(before.toString());
            modification.setAfterSnapshot(snapshot(saved, items, modifiersOf(items)).toString());
            modification.setTotalBefore(totalBefore);
            modification.setTotalAfter(saved.getTotal());
            modification.setRefundedAmount(refunded);
            modificationRepository.save(modification);
            auditService.log(userRepository.findById(principal.userId()).orElse(null), AuditAction.ORDER_MODIFIED, "Order", saved.getId(),
                    "{\"version\":%d,\"totalBefore\":\"%s\",\"totalAfter\":\"%s\",\"refunded\":\"%s\",\"approvedBy\":%s}".formatted(
                            saved.getEditVersion(), totalBefore, saved.getTotal(), refunded,
                            approver == null ? "null" : "\"" + approver + "\""), null);
            realtimePublisher.publishOrderUpdated(saved.getId(), saved.getStatus(), saved.getEditVersion(), orderService.tableTokenOf(saved));
        }
        return new OrderEditResult(orderService.toResponseForEdit(saved), totalBefore, saved.getTotal(), paid, balanceDue,
                preview ? refund : refunded, needsApproval, preview);
    }

    private void assertEditable(OrderEntity order, OrderEditRequest request, UserPrincipal principal) {
        if (order.getEditVersion() != request.version()) {
            throw new ApiException(409, "This order was changed by someone else. Reload it and make your change again.");
        }
        if (order.getVoidedAt() != null || !EDITABLE.contains(order.getStatus())) {
            throw new ApiException(409, "Only orders that are pending, confirmed or being prepared can be edited (this one is "
                    + order.getStatus().name().toLowerCase().replace('_', ' ') + ")");
        }
        if (order.getDiningOrderId() != null) {
            throw new ApiException(409, "This order is part of a course meal. Change it from the table's courses");
        }
        if (order.getGroupSession() != null) {
            throw new ApiException(409, "Group orders cannot be edited after they are placed");
        }
        if (!splitRepository.findByOrderIdOrderByPositionAsc(order.getId()).isEmpty()) {
            throw new ApiException(409, "This bill is split. Remove the split before changing the items");
        }
    }

    /** Money received for the order (successful payments less what was refunded). */
    private BigDecimal netPaid(UUID orderId) {
        return paymentRepository.findByOrderIdAndStatusIn(orderId, List.of(PaymentStatus.SUCCESS, PaymentStatus.REFUNDED)).stream()
                .map(p -> p.getAmount().subtract(p.getRefundedAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .max(BigDecimal.ZERO);
    }

    /** Refunds the difference from the most recent payments first; a reservation deposit cannot be refunded here. */
    private BigDecimal refundDifference(OrderEntity order, BigDecimal amount, UUID requestedBy, UUID approvedBy, String reason) {
        List<PaymentEntity> payments = new ArrayList<>(paymentRepository.findByOrderIdAndStatus(order.getId(), PaymentStatus.SUCCESS));
        payments.sort(Comparator.comparing(PaymentEntity::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder())).reversed());
        BigDecimal left = amount;
        for (PaymentEntity payment : payments) {
            if (left.signum() <= 0) break;
            if (payment.getMethod() == PaymentMethod.RESERVATION_DEPOSIT || payment.refundableAmount().signum() <= 0) continue;
            BigDecimal take = left.min(payment.refundableAmount());
            paymentService.refund(payment.getId(), take, reason == null ? "Order changed" : "Order changed: " + reason, requestedBy, approvedBy);
            left = left.subtract(take);
        }
        if (left.signum() > 0) {
            throw new ApiException(409, "The order would cost less than was paid, but " + left
                    + " was paid from a reservation deposit and cannot be refunded automatically");
        }
        return amount;
    }

    private UUID requireOverride(String overrideToken) {
        if (overrideToken == null || overrideToken.isBlank()) {
            throw new ApiException(403, "A manager needs to approve this change");
        }
        Claims claims;
        try {
            claims = jwtService.parse(overrideToken);
        } catch (ExpiredJwtException ex) {
            throw new ApiException(401, "Manager approval expired. Ask for it again");
        } catch (JwtException | IllegalArgumentException ex) {
            throw new ApiException(401, "Invalid manager approval");
        }
        if (jwtService.tokenType(claims) != TokenType.OVERRIDE) {
            throw new ApiException(401, "Invalid manager approval");
        }
        OverrideActionType action = jwtService.actionType(claims);
        if (action != OverrideActionType.VOID && action != OverrideActionType.REFUND) {
            throw new ApiException(403, "This approval is not for changing orders");
        }
        return jwtService.userId(claims);
    }

    private static void resetPricing(OrderEntity order) {
        order.setDeliveryFee(order.getDeliveryFee().add(order.getDeliveryFeeWaived()));
        order.setDeliveryFeeWaived(BigDecimal.ZERO);
        order.setPromoCode(null);
        order.setPromoDiscount(BigDecimal.ZERO);
        order.setOfferDiscount(BigDecimal.ZERO);
        order.setLoyaltyPointsRedeemed(0);
        order.setLoyaltyDiscount(BigDecimal.ZERO);
    }

    private Map<UUID, List<OrderItemModifierEntity>> modifiersOf(List<OrderItemEntity> items) {
        Map<UUID, List<OrderItemModifierEntity>> byItem = new HashMap<>();
        List<UUID> ids = items.stream().map(OrderItemEntity::getId).filter(java.util.Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return byItem;
        }
        for (OrderItemModifierEntity m : modifierRepository.findByOrderItem_IdInOrderByCreatedAtAsc(ids)) {
            byItem.computeIfAbsent(m.getOrderItem().getId(), k -> new ArrayList<>()).add(m);
        }
        return byItem;
    }

    private ObjectNode snapshot(OrderEntity order, List<OrderItemEntity> items, Map<UUID, List<OrderItemModifierEntity>> modifiers) {
        ObjectNode root = objectMapper.createObjectNode();
        ArrayNode lines = root.putArray("items");
        for (OrderItemEntity item : items) {
            ObjectNode line = lines.addObject();
            line.put("itemId", item.getId() == null ? null : item.getId().toString());
            line.put("menuItemId", item.getMenuItem().getId().toString());
            line.put("name", item.getNameSnapshot());
            line.put("price", item.getPriceSnapshot());
            line.put("quantity", item.getQuantity());
            line.put("notes", item.getNotes());
            ArrayNode options = line.putArray("options");
            modifiers.getOrDefault(item.getId(), List.of()).forEach(m -> options.add(m.getOptionNameSnapshot()));
        }
        root.put("subtotal", order.getSubtotal());
        root.put("discount", order.totalDiscount());
        root.put("promoCode", order.getPromoCode());
        root.put("serviceCharge", order.getServiceCharge());
        root.put("tax", order.getTaxTotal());
        root.put("deliveryFee", order.getDeliveryFee());
        root.put("tip", order.getTipAmount());
        root.put("total", order.getTotal());
        root.put("status", order.getStatus().name());
        return root;
    }

    private com.fasterxml.jackson.databind.JsonNode read(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
