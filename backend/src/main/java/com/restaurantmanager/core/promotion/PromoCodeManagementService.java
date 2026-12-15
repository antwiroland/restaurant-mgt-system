package com.restaurantmanager.core.promotion;

import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.PhoneNormalizer;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.menu.CategoryRepository;
import com.restaurantmanager.core.menu.MenuItemRepository;
import com.restaurantmanager.core.order.OrderChannel;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Manager/admin management of promo codes, their rules, and their redemption records. */
@Service
public class PromoCodeManagementService {
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final PromoCodeRepository promoCodeRepository;
    private final PromoRedemptionRepository redemptionRepository;
    private final BranchRepository branchRepository;
    private final MenuItemRepository menuItemRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    public PromoCodeManagementService(PromoCodeRepository promoCodeRepository,
                                      PromoRedemptionRepository redemptionRepository,
                                      BranchRepository branchRepository,
                                      MenuItemRepository menuItemRepository,
                                      CategoryRepository categoryRepository,
                                      UserRepository userRepository,
                                      AuditService auditService) {
        this.promoCodeRepository = promoCodeRepository;
        this.redemptionRepository = redemptionRepository;
        this.branchRepository = branchRepository;
        this.menuItemRepository = menuItemRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<PromoCodeResponse> listPromoCodes() {
        Map<UUID, Object[]> stats = new HashMap<>();
        redemptionRepository.liveTotals().forEach(row -> stats.put((UUID) row[0], row));
        return promoCodeRepository.findAll().stream()
                .sorted(Comparator
                        .comparing(PromoCodeEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(PromoCodeEntity::getCode, String.CASE_INSENSITIVE_ORDER))
                .map(entity -> toResponse(entity, stats.get(entity.getId())))
                .toList();
    }

    @Transactional
    public PromoCodeResponse createPromoCode(PromoCodeUpsertRequest request) {
        return createPromoCode(request, null);
    }

    @Transactional
    public PromoCodeResponse createPromoCode(PromoCodeUpsertRequest request, UserPrincipal actor) {
        PromoCodeEntity entity = new PromoCodeEntity();
        entity.setUsageCount(0);
        applyRequest(entity, request);
        PromoCodeEntity saved = promoCodeRepository.save(entity);
        audit(actor, saved, "created");
        return toResponse(saved, null);
    }

    @Transactional
    public PromoCodeResponse updatePromoCode(UUID id, PromoCodeUpsertRequest request) {
        return updatePromoCode(id, request, null);
    }

    @Transactional
    public PromoCodeResponse updatePromoCode(UUID id, PromoCodeUpsertRequest request, UserPrincipal actor) {
        PromoCodeEntity entity = promoCodeRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "Promo code not found"));
        applyRequest(entity, request);
        PromoCodeEntity saved = promoCodeRepository.save(entity);
        audit(actor, saved, "updated");
        return toResponse(saved, stats(saved.getId()));
    }

    @Transactional
    public PromoCodeResponse updatePromoCodeStatus(UUID id, boolean active) {
        return updatePromoCodeStatus(id, active, null);
    }

    @Transactional
    public PromoCodeResponse updatePromoCodeStatus(UUID id, boolean active, UserPrincipal actor) {
        PromoCodeEntity entity = promoCodeRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "Promo code not found"));
        entity.setActive(active);
        PromoCodeEntity saved = promoCodeRepository.save(entity);
        audit(actor, saved, active ? "activated" : "deactivated");
        return toResponse(saved, stats(saved.getId()));
    }

    /** Most recent redemptions of one code (newest first). */
    @Transactional(readOnly = true)
    public List<RedemptionResponse> redemptions(UUID id, int limit) {
        if (!promoCodeRepository.existsById(id)) {
            throw new ApiException(404, "Promo code not found");
        }
        return redemptionRepository.findByPromoCodeIdOrderByCreatedAtDesc(id, PageRequest.of(0, Math.max(1, Math.min(limit, 500))))
                .stream()
                .map(r -> new RedemptionResponse(r.getOrderId(), r.getStatus().name(), r.getChannel(), r.getBranchId(),
                        r.getCustomerUserId() != null, r.getCustomerPhone() == null ? null : PhoneNormalizer.mask(r.getCustomerPhone()),
                        r.getDiscountAmount(), r.getDeliveryFeeWaived(), r.getCreatedAt(), r.getReversedAt()))
                .toList();
    }

    /** Uses and money given away per code, for redemptions made in [from, to). */
    @Transactional(readOnly = true)
    public PromoReport report(Instant from, Instant to) {
        if (from == null || to == null || !from.isBefore(to)) {
            throw new ApiException(400, "Choose a start date before the end date");
        }
        Map<UUID, String> codes = new HashMap<>();
        promoCodeRepository.findAll().forEach(p -> codes.put(p.getId(), p.getCode()));
        List<PromoReport.Row> rows = redemptionRepository.totalsByCode(from, to).stream()
                .map(row -> new PromoReport.Row(
                        (UUID) row[0],
                        codes.getOrDefault((UUID) row[0], "?"),
                        ((Number) row[1]).longValue(),
                        ((Number) row[2]).longValue(),
                        money(row[3]),
                        money(row[4])))
                .sorted(Comparator.comparing(PromoReport.Row::discountTotal).thenComparing(PromoReport.Row::deliveryFeeWaived).reversed())
                .toList();
        return new PromoReport(from, to,
                rows.stream().mapToLong(PromoReport.Row::uses).sum(),
                rows.stream().map(PromoReport.Row::discountTotal).reduce(BigDecimal.ZERO, BigDecimal::add),
                rows.stream().map(PromoReport.Row::deliveryFeeWaived).reduce(BigDecimal.ZERO, BigDecimal::add),
                rows);
    }

    private void applyRequest(PromoCodeEntity entity, PromoCodeUpsertRequest request) {
        String normalizedCode = request.code().trim().toUpperCase(Locale.ROOT);
        if (!normalizedCode.matches("[A-Z0-9_-]{3,30}")) {
            throw new ApiException(400, "Codes use 3-30 letters, numbers, '-' or '_'");
        }
        promoCodeRepository.findByCodeIgnoreCase(normalizedCode)
                .filter(existing -> !existing.getId().equals(entity.getId()))
                .ifPresent(existing -> {
                    throw new ApiException(409, "Promo code already exists");
                });
        BigDecimal value = request.discountValue() == null ? BigDecimal.ZERO : request.discountValue();
        switch (request.discountType()) {
            case PERCENTAGE -> {
                if (value.signum() <= 0 || value.compareTo(HUNDRED) > 0) {
                    throw new ApiException(400, "Percentage must be more than 0 and at most 100");
                }
            }
            case FLAT -> {
                if (value.signum() <= 0) {
                    throw new ApiException(400, "Discount amount must be more than 0");
                }
            }
            case FREE_DELIVERY -> value = BigDecimal.ZERO;
        }
        if (request.minOrderAmount() != null && request.minOrderAmount().signum() < 0) {
            throw new ApiException(400, "Minimum order amount cannot be negative");
        }
        if (request.maxDiscount() != null && request.maxDiscount().compareTo(BigDecimal.ZERO) < 0) {
            throw new ApiException(400, "Max discount cannot be negative");
        }
        if (request.usageLimit() != null && request.usageLimit() < 1) {
            throw new ApiException(400, "Usage limit must be at least 1");
        }
        if (request.perCustomerLimit() != null && request.perCustomerLimit() < 1) {
            throw new ApiException(400, "Per-customer limit must be at least 1");
        }
        if (request.startsAt() != null && request.expiryDate() != null && !request.startsAt().isBefore(request.expiryDate())) {
            throw new ApiException(400, "The start must be before the expiry");
        }
        Set<UUID> branches = ids(request.branchIds());
        if (!branches.isEmpty() && branchRepository.findAllById(branches).size() != branches.size()) {
            throw new ApiException(400, "Unknown branch in the branch list");
        }
        Set<UUID> dishes = ids(request.menuItemIds());
        if (!dishes.isEmpty() && menuItemRepository.findAllById(dishes).size() != dishes.size()) {
            throw new ApiException(400, "Unknown dish in the item list");
        }
        Set<UUID> categories = ids(request.categoryIds());
        if (!categories.isEmpty() && categoryRepository.findAllById(categories).size() != categories.size()) {
            throw new ApiException(400, "Unknown category in the category list");
        }
        if (request.discountType() == DiscountType.FREE_DELIVERY && (!dishes.isEmpty() || !categories.isEmpty())) {
            throw new ApiException(400, "Free delivery applies to the whole order; remove the dish and category limits");
        }
        Set<UUID> customers = resolveCustomers(request.customerPhones());
        if (request.customerSpecific() && customers.isEmpty()) {
            throw new ApiException(400, "Add at least one customer phone number for a customer-specific code");
        }

        entity.setCode(normalizedCode);
        entity.setDescription(blankToNull(request.description()));
        entity.setDiscountType(request.discountType());
        entity.setDiscountValue(value);
        entity.setMinOrderAmount(request.minOrderAmount() == null ? BigDecimal.ZERO : request.minOrderAmount());
        entity.setMaxDiscount(request.discountType() == DiscountType.FREE_DELIVERY ? null : request.maxDiscount());
        entity.setStartsAt(request.startsAt());
        entity.setExpiryDate(request.expiryDate());
        entity.setUsageLimit(request.usageLimit());
        entity.setPerCustomerLimit(request.perCustomerLimit());
        entity.setChannelSet(request.channels());
        entity.setCustomerSpecific(request.customerSpecific());
        replace(entity.getBranchIds(), branches);
        replace(entity.getMenuItemIds(), dishes);
        replace(entity.getCategoryIds(), categories);
        replace(entity.getCustomerUserIds(), request.customerSpecific() ? customers : Set.of());
        entity.setActive(request.active());
    }

    /** Customer accounts for the given phone numbers; every number must belong to a customer. */
    private Set<UUID> resolveCustomers(List<String> phones) {
        Set<UUID> ids = new HashSet<>();
        if (phones == null) {
            return ids;
        }
        for (String raw : phones) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String phone = PhoneNormalizer.toE164(raw);
            UserEntity user = userRepository.findByPhoneAnyFormat(phone)
                    .filter(u -> u.getRole() == Role.CUSTOMER)
                    .orElseThrow(() -> new ApiException(400, "No customer account uses " + phone));
            ids.add(user.getId());
        }
        return ids;
    }

    private void audit(UserPrincipal actor, PromoCodeEntity promo, String what) {
        UserEntity user = actor == null ? null : userRepository.findById(actor.userId()).orElse(null);
        auditService.log(user, AuditAction.PROMO_CODE_CHANGED, "PromoCode", promo.getId(),
                "{\"code\":\"%s\",\"change\":\"%s\",\"active\":%s}".formatted(promo.getCode(), what, promo.isActive()), null);
    }

    private Object[] stats(UUID id) {
        return redemptionRepository.liveTotals().stream().filter(row -> id.equals(row[0])).findFirst().orElse(null);
    }

    private PromoCodeResponse toResponse(PromoCodeEntity entity, Object[] stats) {
        List<String> customerPhones = entity.getCustomerUserIds().isEmpty() ? List.of()
                : userRepository.findAllById(entity.getCustomerUserIds()).stream().map(UserEntity::getPhone).sorted().toList();
        return new PromoCodeResponse(
                entity.getId(),
                entity.getCode(),
                entity.getDescription(),
                entity.getDiscountType(),
                entity.getDiscountValue(),
                entity.getMinOrderAmount(),
                entity.getMaxDiscount(),
                entity.getExpiryDate(),
                entity.getUsageLimit(),
                entity.getUsageCount(),
                entity.isActive(),
                entity.getCreatedAt(),
                entity.getStartsAt(),
                entity.getPerCustomerLimit(),
                entity.getChannels() == null ? List.of() : entity.channelSet().stream().sorted().toList(),
                entity.getBranchIds().stream().sorted().toList(),
                entity.getMenuItemIds().stream().sorted().toList(),
                entity.getCategoryIds().stream().sorted().toList(),
                entity.isCustomerSpecific(),
                customerPhones,
                stats == null ? 0 : ((Number) stats[1]).longValue(),
                stats == null ? BigDecimal.ZERO : money(stats[2])
        );
    }

    private static Set<UUID> ids(Collection<UUID> values) {
        return values == null ? new HashSet<>() : new HashSet<>(values);
    }

    private static <T> void replace(Set<T> target, Set<T> values) {
        target.retainAll(values);
        target.addAll(values);
    }

    private static BigDecimal money(Object value) {
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString()).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    /**
     * Create/update body. Fields after {@code active} are optional: empty lists mean "no restriction", so older
     * clients keep working unchanged.
     */
    public record PromoCodeUpsertRequest(
            @NotBlank @Size(max = 30) String code,
            @Size(max = 1000) String description,
            @NotNull DiscountType discountType,
            BigDecimal discountValue,
            BigDecimal minOrderAmount,
            BigDecimal maxDiscount,
            Instant expiryDate,
            @Min(1) Integer usageLimit,
            boolean active,
            Instant startsAt,
            @Min(1) Integer perCustomerLimit,
            Set<OrderChannel> channels,
            @Size(max = 100) List<UUID> branchIds,
            @Size(max = 500) List<UUID> menuItemIds,
            @Size(max = 100) List<UUID> categoryIds,
            boolean customerSpecific,
            @Size(max = 500) List<@Pattern(regexp = "[+0-9 ()-]{6,25}") String> customerPhones
    ) {
        /** The original shape, kept for callers that only set the basics. */
        public PromoCodeUpsertRequest(String code, String description, DiscountType discountType, BigDecimal discountValue,
                                      BigDecimal minOrderAmount, BigDecimal maxDiscount, Instant expiryDate,
                                      Integer usageLimit, boolean active) {
            this(code, description, discountType, discountValue, minOrderAmount, maxDiscount, expiryDate, usageLimit, active,
                    null, null, null, null, null, null, false, null);
        }
    }

    public record PromoCodeStatusRequest(boolean active) {}

    public record PromoCodeResponse(
            UUID id,
            String code,
            String description,
            DiscountType discountType,
            BigDecimal discountValue,
            BigDecimal minOrderAmount,
            BigDecimal maxDiscount,
            Instant expiryDate,
            Integer usageLimit,
            int usageCount,
            boolean active,
            Instant createdAt,
            Instant startsAt,
            Integer perCustomerLimit,
            /** Empty = every channel. */
            List<OrderChannel> channels,
            List<UUID> branchIds,
            List<UUID> menuItemIds,
            List<UUID> categoryIds,
            boolean customerSpecific,
            List<String> customerPhones,
            long redemptionCount,
            /** Item discounts plus delivery fees waived, for live (not reversed) redemptions. */
            BigDecimal discountGiven
    ) {}

    /** No customer names; the phone is masked. */
    public record RedemptionResponse(UUID orderId, String status, String channel, UUID branchId, boolean signedInCustomer,
                                     String customerPhoneMasked, BigDecimal discountAmount, BigDecimal deliveryFeeWaived,
                                     Instant redeemedAt, Instant reversedAt) {}

    public record PromoReport(Instant from, Instant to, long totalUses, BigDecimal totalDiscount,
                              BigDecimal totalDeliveryFeeWaived, List<Row> codes) {
        public record Row(UUID promoCodeId, String code, long uses, long reversed, BigDecimal discountTotal,
                          BigDecimal deliveryFeeWaived) {}
    }
}
