package com.restaurantmanager.core.order;

import com.restaurantmanager.core.auth.otp.OtpPurpose;
import com.restaurantmanager.core.auth.otp.OtpService;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.PhoneNormalizer;
import com.restaurantmanager.core.common.SecureCodes;
import com.restaurantmanager.core.order.dto.OrderTrackRequests;
import com.restaurantmanager.core.order.dto.PublicOrderTrackView;
import com.restaurantmanager.core.payment.PaymentEntity;
import com.restaurantmanager.core.payment.PaymentRepository;
import com.restaurantmanager.core.payment.PaymentStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Tracking codes for pickup and delivery orders, and the public tracking page behind them.
 *
 * <p>Two levels of access: the tracking code alone shows progress, items and totals; personal and handover
 * details need an SMS code sent to the phone on the order, which yields a short-lived access token bound to that
 * order.
 */
@Service
public class OrderTrackingService {
    static final String CODE_PREFIX = "TRK";
    static final int CODE_LENGTH = 8; // 40 bits
    private static final int MAX_ATTEMPTS = 5;
    private static final Duration ACCESS_TTL = Duration.ofHours(12);
    private static final String NOT_FOUND = "Order not found. Check the tracking code and try again";

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderItemModifierRepository modifierRepository;
    private final PaymentRepository paymentRepository;
    private final SecureCodes secureCodes;
    private final OtpService otpService;

    public OrderTrackingService(OrderRepository orderRepository,
                                OrderItemRepository orderItemRepository,
                                OrderItemModifierRepository modifierRepository,
                                PaymentRepository paymentRepository,
                                SecureCodes secureCodes,
                                OtpService otpService) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.modifierRepository = modifierRepository;
        this.paymentRepository = paymentRepository;
        this.secureCodes = secureCodes;
        this.otpService = otpService;
    }

    public static boolean isTrackable(OrderType type) {
        return type == OrderType.PICKUP || type == OrderType.DELIVERY;
    }

    /** Gives a pickup/delivery order a fresh tracking code (before it is saved). Returns the formatted code. */
    public String assignCode(OrderEntity order) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String code = SecureCodes.random(CODE_LENGTH);
            String hash = secureCodes.hash(code);
            if (!orderRepository.existsByTrackingCodeHash(hash)) {
                order.setTrackingCodeHash(hash);
                order.setTrackingCodeSealed(secureCodes.encrypt(code));
                return format(code);
            }
        }
        throw new DataIntegrityViolationException("Could not allocate a unique tracking code");
    }

    /** The formatted code for owners and staff, or null when the order has none. */
    public String codeOf(OrderEntity order) {
        return secureCodes.decrypt(order.getTrackingCodeSealed()).map(OrderTrackingService::format).orElse(null);
    }

    @Transactional(readOnly = true)
    public PublicOrderTrackView track(OrderTrackRequests.Track request) {
        OrderEntity order = requireByCode(request.code());
        boolean verified = tokenGrantsAccess(request.accessToken(), order);
        return toView(order, verified);
    }

    /** Texts a verification code to the phone on the order. */
    @Transactional
    public OrderTrackRequests.VerifyChallenge requestVerification(String code) {
        OrderEntity order = requireByCode(code);
        String phone = order.getCustomerPhone();
        if (phone == null || PhoneNormalizer.tryNormalize(phone).isEmpty()) {
            throw new ApiException(409, "This order has no phone number to verify. Please contact the restaurant");
        }
        OtpService.OtpRequestResult result = otpService.request(phone, OtpPurpose.ORDER_TRACKING);
        return new OrderTrackRequests.VerifyChallenge(PhoneNormalizer.mask(phone), result.expiresInSeconds(), result.resendAfterSeconds());
    }

    @Transactional
    public OrderTrackRequests.AccessGrant verify(String code, String otp) {
        OrderEntity order = requireByCode(code);
        if (order.getCustomerPhone() == null) {
            throw new ApiException(409, "This order has no phone number to verify");
        }
        otpService.verify(order.getCustomerPhone(), otp, OtpPurpose.ORDER_TRACKING);
        long expires = Instant.now().plus(ACCESS_TTL).getEpochSecond();
        String payload = order.getId() + ":" + expires;
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8))
                + "." + secureCodes.hash("track-access:" + payload);
        return new OrderTrackRequests.AccessGrant(token, ACCESS_TTL.toSeconds());
    }

    // ---------------------------------------------------------------------------------------------------------

    private OrderEntity requireByCode(String raw) {
        String code = SecureCodes.canonical(raw, CODE_PREFIX, CODE_LENGTH).orElseThrow(() -> new ApiException(404, NOT_FOUND));
        for (String hash : secureCodes.candidateHashes(code)) {
            Optional<OrderEntity> found = orderRepository.findByTrackingCodeHash(hash);
            if (found.isPresent()) {
                OrderEntity order = found.get();
                if (!hash.equals(secureCodes.hash(code))) {
                    // Stored under a previous secret: re-store under the current one (kept when the transaction writes).
                    order.setTrackingCodeHash(secureCodes.hash(code));
                    order.setTrackingCodeSealed(secureCodes.encrypt(code));
                }
                return order;
            }
        }
        throw new ApiException(404, NOT_FOUND);
    }

    private boolean tokenGrantsAccess(String token, OrderEntity order) {
        if (token == null || token.isBlank()) {
            return false;
        }
        int dot = token.indexOf('.');
        if (dot <= 0) {
            return false;
        }
        try {
            String payload = new String(Base64.getUrlDecoder().decode(token.substring(0, dot)), StandardCharsets.UTF_8);
            if (!secureCodes.verify("track-access:" + payload, token.substring(dot + 1))) {
                return false;
            }
            String[] parts = payload.split(":");
            return parts.length == 2
                    && UUID.fromString(parts[0]).equals(order.getId())
                    && Long.parseLong(parts[1]) > Instant.now().getEpochSecond();
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private PublicOrderTrackView toView(OrderEntity order, boolean verified) {
        BigDecimal paid = paymentRepository.findByOrderIdAndStatus(order.getId(), PaymentStatus.SUCCESS).stream()
                .map(PaymentEntity::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String paymentStatus = paid.compareTo(order.getTotal()) >= 0 && order.getTotal().signum() > 0 ? "PAID"
                : paid.signum() > 0 ? "PARTIALLY_PAID" : "UNPAID";

        List<OrderItemEntity> items = orderItemRepository.findByOrderId(order.getId());
        Map<UUID, List<String>> optionsByItem = new HashMap<>();
        modifierRepository.findByOrderItem_IdInOrderByCreatedAtAsc(items.stream().map(OrderItemEntity::getId).toList())
                .forEach(m -> optionsByItem.computeIfAbsent(m.getOrderItem().getId(), k -> new java.util.ArrayList<>())
                        .add(m.getOptionNameSnapshot()));

        PublicOrderTrackView.Private details = verified ? new PublicOrderTrackView.Private(
                order.getCustomerName(),
                order.getCustomerPhone(),
                order.getDeliveryAddress(),
                order.getPickupCode(),
                order.getType() == OrderType.DELIVERY ? order.getRiderLatitude() : null,
                order.getType() == OrderType.DELIVERY ? order.getRiderLongitude() : null,
                order.getType() == OrderType.DELIVERY ? order.getRiderLocationAt() : null) : null;

        return new PublicOrderTrackView(
                codeOf(order),
                order.getType(),
                order.getStatus(),
                CustomerOrderProgress.of(order.getType(), order.getStatus(), "PAID".equals(paymentStatus)),
                paymentStatus,
                order.getBranch() == null ? null : order.getBranch().getName(),
                order.getCreatedAt(),
                order.getUpdatedAt(),
                Optional.ofNullable(order.getType() == OrderType.DELIVERY ? order.getEstimatedDeliveryTime() : order.getPickupTime()).orElse(null),
                order.getCancelReason(),
                items.stream().map(i -> new PublicOrderTrackView.Item(i.getNameSnapshot(), i.getQuantity(),
                        optionsByItem.getOrDefault(i.getId(), List.of()))).toList(),
                order.getSubtotal(),
                order.totalDiscount(),
                order.getDeliveryFee(),
                order.getTotal(),
                order.getCustomerPhone() == null ? null : PhoneNormalizer.mask(order.getCustomerPhone()),
                verified,
                details);
    }

    static String format(String canonical) {
        return CODE_PREFIX + "-" + SecureCodes.group(canonical, 4);
    }
}
