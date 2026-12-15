package com.restaurantmanager.core.store.report;

import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.waybill.WaybillStatus;
import com.restaurantmanager.core.store.waybill.WaybillDocumentStatus;
import com.restaurantmanager.core.store.common.ApprovalMode;
import com.restaurantmanager.core.store.receiving.ReceiptStatus;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.catalog.StoreItemRepository;
import com.restaurantmanager.core.store.ledger.MovementType;
import com.restaurantmanager.core.store.ledger.StockQueryService;
import com.restaurantmanager.core.store.ledger.StockQueryService.MovementFilter;
import com.restaurantmanager.core.store.ledger.StockQueryService.MovementView;
import com.restaurantmanager.core.store.ledger.StockQueryService.StockStatus;
import com.restaurantmanager.core.store.ledger.StoreBalanceEntity;
import com.restaurantmanager.core.store.ledger.StoreBalanceRepository;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.location.StoreLocationService;
import com.restaurantmanager.core.store.requisition.RequisitionEntity;
import com.restaurantmanager.core.store.requisition.RequisitionService;
import com.restaurantmanager.core.store.requisition.RequisitionStatus;
import com.restaurantmanager.core.store.returns.ReturnService;
import com.restaurantmanager.core.store.returns.ReturnService.ObligationFilter;
import com.restaurantmanager.core.store.returns.ReturnService.ObligationView;
import com.restaurantmanager.core.store.returns.ReturnService.ReturnView;
import com.restaurantmanager.core.store.returns.WriteOffService;
import com.restaurantmanager.core.store.returns.WriteOffStatus;
import com.restaurantmanager.core.store.waybill.WaybillService;
import com.restaurantmanager.core.store.waybill.WaybillService.WaybillSummary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** One-screen summary of the stores the user can see, built from the same scoped queries as the lists. */
@Service
public class StoreDashboardService {
    private final StoreLocationService locations;
    private final StoreItemRepository itemRepository;
    private final StoreBalanceRepository balanceRepository;
    private final StockQueryService stock;
    private final RequisitionService requisitions;
    private final WaybillService waybills;
    private final ReturnService returns;
    private final WriteOffService writeOffs;
    private final GoodsReceiptService receipts;

    public StoreDashboardService(StoreLocationService locations, StoreItemRepository itemRepository,
                                 StoreBalanceRepository balanceRepository, StockQueryService stock,
                                 RequisitionService requisitions, WaybillService waybills, ReturnService returns,
                                 WriteOffService writeOffs, GoodsReceiptService receipts) {
        this.receipts = receipts;
        this.locations = locations;
        this.itemRepository = itemRepository;
        this.balanceRepository = balanceRepository;
        this.stock = stock;
        this.requisitions = requisitions;
        this.waybills = waybills;
        this.returns = returns;
        this.writeOffs = writeOffs;
    }

    public record Filter(UUID branchId, UUID storeId, UUID departmentId, UUID categoryId, LocalDate from, LocalDate to) {}

    @Transactional(readOnly = true)
    public Dashboard dashboard(StoreAccess access, Filter f) {
        LocalDate today = requisitions.today();
        ZoneId zone = requisitions.zone();
        LocalDate to = f.to() == null ? today : f.to();
        LocalDate from = f.from() == null ? to.minusDays(29) : f.from();

        // ---- stock
        List<StoreEntity> stores = locations.scope(access, f.branchId(), f.storeId(), false);
        Set<UUID> storeIds = stores.stream().map(StoreEntity::getId).collect(Collectors.toSet());
        List<StoreItemEntity> items = itemRepository.findAll().stream()
                .filter(StoreItemEntity::isActive)
                .filter(i -> f.categoryId() == null || f.categoryId().equals(i.getCategory().getId()))
                .toList();
        Map<UUID, List<StoreBalanceEntity>> balances = storeIds.isEmpty() ? Map.of()
                : balanceRepository.findByStoreIdIn(storeIds).stream().collect(Collectors.groupingBy(StoreBalanceEntity::getItemId));
        BigDecimal value = BigDecimal.ZERO;
        BigDecimal onLoanValue = BigDecimal.ZERO;
        BigDecimal quarantineValue = BigDecimal.ZERO;
        int low = 0;
        int out = 0;
        int quarantineItems = 0;
        List<StockAlert> alerts = new ArrayList<>();
        Map<String, BigDecimal> valueByCategory = new LinkedHashMap<>();
        for (StoreItemEntity item : items) {
            List<StoreBalanceEntity> rows = balances.getOrDefault(item.getId(), List.of());
            BigDecimal available = rows.stream().map(StoreBalanceEntity::getAvailable).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal quarantine = rows.stream().map(StoreBalanceEntity::getQuarantine).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal onLoan = rows.stream().map(StoreBalanceEntity::getOnLoan).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cost = item.getCostPrice() == null ? BigDecimal.ZERO : item.getCostPrice();
            BigDecimal itemValue = available.multiply(cost);
            value = value.add(itemValue);
            onLoanValue = onLoanValue.add(onLoan.multiply(cost));
            quarantineValue = quarantineValue.add(quarantine.multiply(cost));
            valueByCategory.merge(item.getCategory().getName(), itemValue, BigDecimal::add);
            if (quarantine.signum() > 0) quarantineItems++;
            StockStatus status = StockQueryService.status(available, item);
            if (status == StockStatus.OUT) out++;
            if (status == StockStatus.LOW) low++;
            if (status != StockStatus.OK) {
                alerts.add(new StockAlert(item.getId(), item.getSku(), item.getName(), item.getBaseUnit().getCode(), available,
                        item.getReorderLevel(), item.getMinLevel(), status));
            }
        }
        alerts.sort(Comparator.comparing((StockAlert a) -> a.status() == StockStatus.OUT ? 0 : 1).thenComparing(StockAlert::name));

        // ---- requisitions
        List<RequisitionEntity> reqs = requisitions.filtered(access, new RequisitionService.ListFilter(null, null,
                f.storeId(), f.departmentId(), f.branchId(), null, null, null));
        int pendingEndorsement = (int) reqs.stream().filter(r -> r.getStatus() == RequisitionStatus.SUBMITTED).count();
        int pendingApproval = (int) reqs.stream().filter(r -> r.getStatus() == RequisitionStatus.PENDING_APPROVAL).count();
        int pendingManagerApproval = (int) reqs.stream().filter(r -> r.getStatus() == RequisitionStatus.PENDING_APPROVAL
                && r.getApprovalMode() != ApprovalMode.STORE).count();
        int pendingStoreReview = pendingApproval - pendingManagerApproval;
        int awaitingIssue = (int) reqs.stream().filter(r -> RequisitionStatus.ISSUABLE.contains(r.getStatus())).count();
        int myDecisions = requisitions.filtered(access, new RequisitionService.ListFilter(null, "approvals",
                f.storeId(), f.departmentId(), f.branchId(), null, null, null)).size();
        Map<String, Long> byDepartment = new LinkedHashMap<>();
        requisitions.summaries(reqs.stream()
                        .filter(r -> !r.getCreatedAt().atZone(zone).toLocalDate().isBefore(from)
                                && !r.getCreatedAt().atZone(zone).toLocalDate().isAfter(to))
                        .toList())
                .forEach(s -> {
                    byDepartment.merge(Objects.requireNonNullElse(s.departmentName(), "Unknown"), 1L, Long::sum);
                });

        // ---- returnables
        List<ObligationView> open = returns.allObligations(access, new ObligationFilter("open", f.branchId(), f.storeId(),
                f.departmentId(), null, null, null, null, null, false));
        List<ObligationView> overdue = open.stream().filter(ObligationView::overdue)
                .sorted(Comparator.comparingLong(ObligationView::daysOverdue).reversed()).toList();
        BigDecimal outstandingValue = open.stream().map(ObligationView::outstandingValue).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int dueSoon = (int) open.stream().filter(o -> !o.overdue() && !o.expectedReturnDate().isAfter(today.plusDays(2))).count();

        int pendingWriteOffs = access.has(StorePermission.WRITE_OFF_APPROVE) || access.has(StorePermission.WRITE_OFF_REQUEST)
                ? writeOffs.all(access, new WriteOffService.WriteOffFilter(WriteOffStatus.PENDING_APPROVAL, f.branchId(), f.storeId(), null, null)).size()
                : 0;

        // ---- recent activity
        List<MovementView> movements = stores.isEmpty() ? List.of() : stock.allMovements(access, new MovementFilter(f.branchId(), f.storeId(),
                null, null, f.departmentId(), from.atStartOfDay(zone).toInstant(), to.plusDays(1).atStartOfDay(zone).toInstant(), null));
        Map<MovementType, Long> movementCounts = new EnumMap<>(MovementType.class);
        movements.forEach(m -> movementCounts.merge(m.type(), 1L, Long::sum));
        List<WaybillSummary> recentIssues = waybills.all(access, new WaybillService.ListFilter(null, f.storeId(), f.departmentId(),
                f.branchId(), null, null, null, false, false)).stream().limit(6).toList();
        List<WaybillSummary> paperOutstanding = waybills.all(access, new WaybillService.ListFilter(null, f.storeId(), f.departmentId(),
                f.branchId(), null, null, null, false, false, null)).stream()
                .filter(w -> w.status() != WaybillStatus.REVERSED && (w.documentStatus() == WaybillDocumentStatus.AWAITING_SIGNED_COPY
                        || w.documentStatus() == WaybillDocumentStatus.SIGNED_COPY_UPLOADED)).toList();
        int awaitingSignedCopy = (int) paperOutstanding.stream().filter(w -> w.documentStatus() == WaybillDocumentStatus.AWAITING_SIGNED_COPY).count();
        int signedCopiesToCheck = paperOutstanding.size() - awaitingSignedCopy;
        boolean seesDeliveries = access.has(StorePermission.VIEW) || access.has(StorePermission.STOCK_RECEIVE)
                || access.has(StorePermission.RECEIPT_CREATE) || access.has(StorePermission.SUPPLIER_VIEW);
        List<GoodsReceiptService.ReceiptView> deliveries = seesDeliveries
                ? receipts.all(access, new GoodsReceiptService.ReceiptFilter(f.branchId(), f.storeId(), null, null, null, null, null)) : List.of();
        int draftDeliveries = (int) deliveries.stream().filter(r -> r.status().equals(ReceiptStatus.DRAFT.name())).count();
        List<GoodsReceiptService.ReceiptView> recentDeliveries = deliveries.stream()
                .filter(r -> !r.status().equals(ReceiptStatus.CANCELLED.name())).limit(6).toList();
        List<ReturnView> recentReturns = returns.allReturns(access, new ReturnService.ReturnFilter(f.branchId(), f.storeId(),
                f.departmentId(), null, null, null)).stream().limit(6).toList();

        boolean seesStock = access.has(StorePermission.VIEW);
        return new Dashboard(from, to,
                new Totals(items.size(), stores.size(), money(value), money(onLoanValue), money(quarantineValue), low, out,
                        quarantineItems, pendingEndorsement, pendingApproval, awaitingIssue, myDecisions, open.size(),
                        overdue.size(), dueSoon, money(outstandingValue), pendingWriteOffs, pendingManagerApproval,
                        pendingStoreReview, awaitingSignedCopy, signedCopiesToCheck, draftDeliveries),
                seesStock ? alerts.stream().limit(10).toList() : List.of(),
                overdue.stream().limit(8).toList(),
                seesStock ? movements.stream().limit(10).toList() : List.of(),
                recentIssues, recentReturns,
                movementCounts.entrySet().stream().map(e -> new Count(e.getKey().name(), e.getValue())).toList(),
                byDepartment.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                        .map(e -> new Count(e.getKey(), e.getValue())).toList(),
                seesStock ? valueByCategory.entrySet().stream().filter(e -> e.getValue().signum() > 0)
                        .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
                        .map(e -> new Amount(e.getKey(), money(e.getValue()))).toList() : List.of(),
                recentDeliveries);
    }

    private static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    public record Totals(int activeItems, int stores, BigDecimal stockValue, BigDecimal onLoanValue, BigDecimal quarantineValue,
                         int lowStock, int outOfStock, int quarantineItems, int pendingEndorsement, int pendingApproval,
                         int awaitingIssue, int awaitingMyDecision, int outstandingReturnables, int overdueReturnables,
                         int dueWithinTwoDays, BigDecimal outstandingValue, int pendingWriteOffs, int pendingManagerApproval,
                         int pendingStoreReview, int awaitingSignedCopy, int signedCopiesToCheck, int draftDeliveries) {}

    public record StockAlert(UUID itemId, String sku, String name, String unitCode, BigDecimal available,
                             BigDecimal reorderLevel, BigDecimal minLevel, StockStatus status) {}

    public record Count(String label, long count) {}

    public record Amount(String label, BigDecimal amount) {}

    public record Dashboard(LocalDate from, LocalDate to, Totals totals, List<StockAlert> stockAlerts,
                            List<ObligationView> overdue, List<MovementView> recentMovements,
                            List<WaybillSummary> recentIssues, List<ReturnView> recentReturns,
                            List<Count> movementsByType, List<Count> requisitionsByDepartment,
                            List<Amount> valueByCategory, List<GoodsReceiptService.ReceiptView> recentDeliveries) {}
}
