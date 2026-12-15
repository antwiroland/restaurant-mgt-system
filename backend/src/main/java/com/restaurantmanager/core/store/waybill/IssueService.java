package com.restaurantmanager.core.store.waybill;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.hr.employee.EmployeeRepository;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.IssueClassification;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.common.ApprovalHistoryService;
import com.restaurantmanager.core.store.common.ApprovalMode;
import com.restaurantmanager.core.store.common.DocumentNumberService;
import com.restaurantmanager.core.store.common.DocumentType;
import com.restaurantmanager.core.store.common.Quantities;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.store.common.StoreLookups;
import com.restaurantmanager.core.store.common.StoreSettingsService;
import com.restaurantmanager.core.store.common.Texts;
import com.restaurantmanager.core.store.ledger.MovementType;
import com.restaurantmanager.core.store.ledger.StockLedgerService;
import com.restaurantmanager.core.store.ledger.StockState;
import com.restaurantmanager.core.store.ledger.StoreBalanceEntity;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.location.StoreLocationService;
import com.restaurantmanager.core.store.requisition.RequisitionEntity;
import com.restaurantmanager.core.store.requisition.RequisitionItemEntity;
import com.restaurantmanager.core.store.requisition.RequisitionRepository;
import com.restaurantmanager.core.store.requisition.RequisitionService;
import com.restaurantmanager.core.store.requisition.RequisitionStatus;
import com.restaurantmanager.core.store.returns.ReturnObligationEntity;
import com.restaurantmanager.core.store.returns.ReturnObligationRepository;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Issues stock against an approved requisition. In one transaction it locks the requisition and the store balances,
 * checks every quantity, writes the waybill (with frozen copies of each line), moves the stock in the ledger
 * (non-returnable: out of the store; returnable: from available to on loan) and opens a return obligation for every
 * returnable line. A retried request with the same {@code requestKey} returns the first waybill and moves nothing.
 */
@Service
public class IssueService {
    private static final Set<Role> STAFF = EnumSet.of(Role.ADMIN, Role.MANAGER, Role.CASHIER, Role.RIDER, Role.CHEF, Role.STORE);

    private final RequisitionRepository requisitionRepository;
    private final RequisitionService requisitions;
    private final WaybillRepository waybillRepository;
    private final ReturnObligationRepository obligationRepository;
    private final StockLedgerService ledger;
    private final StoreLocationService locations;
    private final DocumentNumberService numbers;
    private final StoreSettingsService settings;
    private final ApprovalHistoryService history;
    private final UserRepository userRepository;
    private final EmployeeRepository employeeRepository;
    private final StoreLookups lookups;
    private final StoreAuditService audit;

    public IssueService(RequisitionRepository requisitionRepository, RequisitionService requisitions,
                        WaybillRepository waybillRepository, ReturnObligationRepository obligationRepository,
                        StockLedgerService ledger, StoreLocationService locations, DocumentNumberService numbers,
                        StoreSettingsService settings, ApprovalHistoryService history, UserRepository userRepository,
                        EmployeeRepository employeeRepository, StoreLookups lookups, StoreAuditService audit) {
        this.requisitionRepository = requisitionRepository;
        this.requisitions = requisitions;
        this.waybillRepository = waybillRepository;
        this.obligationRepository = obligationRepository;
        this.ledger = ledger;
        this.locations = locations;
        this.numbers = numbers;
        this.settings = settings;
        this.history = history;
        this.userRepository = userRepository;
        this.employeeRepository = employeeRepository;
        this.lookups = lookups;
        this.audit = audit;
    }

    /** Returns the waybill id (new, or the earlier one for a repeated request key). */
    @Transactional
    public UUID issue(StoreAccess access, UUID requisitionId, IssueRequest request) {
        access.require(StorePermission.ISSUE);
        String key = request.requestKey().trim();
        var earlier = waybillRepository.findByRequestKey(key);
        if (earlier.isPresent()) {
            if (!earlier.get().getRequisitionId().equals(requisitionId)) {
                throw new ApiException(409, "This request key was already used for another issue");
            }
            return earlier.get().getId();
        }

        RequisitionEntity r = requisitionRepository.lockById(requisitionId)
                .orElseThrow(() -> new ApiException(404, "Requisition not found"));
        if (!requisitions.canView(access, r)) {
            throw new ApiException(404, "Requisition not found");
        }
        // A duplicate submit that waited for the lock finds the first one's waybill here.
        var firstAttempt = waybillRepository.findByRequestKey(key);
        if (firstAttempt.isPresent()) {
            return firstAttempt.get().getId();
        }
        if (request.version() != null && request.version() != r.getVersion()) {
            throw new ApiException(409, "This requisition changed since you opened it. Reload it and try again");
        }
        if (!RequisitionStatus.ISSUABLE.contains(r.getStatus())) {
            throw new ApiException(409, "Stock can only be issued on an approved requisition; this one is "
                    + RequisitionService.label(r.getStatus()));
        }
        StoreEntity store = locations.store(r.getStoreId());
        access.assertOperate(store);
        if (!store.isActive()) {
            throw new ApiException(400, store.getName() + " is closed");
        }
        // Separation of duties: where the requisition needed an independent decision, its requester does not issue it too.
        if ((r.getApprovalMode() == ApprovalMode.MANAGER || r.getApprovalMode() == ApprovalMode.STORE)
                && access.isSelf(r.getRequestedBy()) && !settings.current().isAllowSelfApproval()) {
            throw new ApiException(403, "You raised this requisition, so another store officer must issue it");
        }

        UserEntity recipient = recipient(access, r, request.recipientUserId());

        Map<UUID, RequisitionItemEntity> lines = r.getLines().stream()
                .collect(Collectors.toMap(RequisitionItemEntity::getId, l -> l));
        Map<UUID, IssueLine> wanted = new LinkedHashMap<>();
        for (IssueLine line : request.lines()) {
            if (!lines.containsKey(line.lineId())) {
                throw new ApiException(400, "A line in the issue is not on this requisition");
            }
            if (wanted.put(line.lineId(), line) != null) {
                throw new ApiException(400, "Each requisition line may appear once in an issue");
            }
        }
        LocalDate today = requisitions.today();
        Map<UUID, BigDecimal> quantities = new HashMap<>();
        boolean anyCancel = false;
        for (IssueLine line : wanted.values()) {
            RequisitionItemEntity row = lines.get(line.lineId());
            StoreItemEntity item = row.getItem();
            BigDecimal qty = Quantities.nonNegative(line.quantity() == null ? BigDecimal.ZERO : line.quantity(), item.getBaseUnit(),
                    "Quantity of " + item.getName());
            if (qty.compareTo(row.remaining()) > 0) {
                throw new ApiException(400, "Only " + Quantities.plain(row.remaining()) + " " + item.getBaseUnit().getCode() + " of "
                        + item.getName() + " is left to issue on this requisition");
            }
            if (qty.signum() > 0) {
                quantities.put(row.getId(), qty);
            }
            anyCancel |= line.cancelRest() && row.remaining().subtract(qty).signum() > 0;
        }
        if (quantities.isEmpty()) {
            throw new ApiException(400, "Enter a quantity to issue for at least one item"
                    + (anyCancel ? " (to cancel what is left without issuing, close the remaining quantities)" : ""));
        }
        String shortfall = anyCancel ? Texts.required(request.shortfallReason(), "A reason for not issuing the rest") : null;

        // Lock the balances in item order and check every line before moving anything.
        Set<UUID> itemIds = quantities.keySet().stream().map(id -> lines.get(id).getItem().getId()).collect(Collectors.toSet());
        Map<UUID, StoreBalanceEntity> balances = ledger.lock(store, itemIds, false);
        for (Map.Entry<UUID, BigDecimal> q : quantities.entrySet()) {
            StoreItemEntity item = lines.get(q.getKey()).getItem();
            StoreBalanceEntity balance = balances.get(item.getId());
            BigDecimal available = balance == null ? BigDecimal.ZERO : balance.getAvailable();
            if (available.compareTo(q.getValue()) < 0) {
                throw new ApiException(409, "Not enough " + item.getName() + " available in " + store.getName() + ": "
                        + Quantities.plain(available) + " " + item.getBaseUnit().getCode() + " there, "
                        + Quantities.plain(q.getValue()) + " to issue");
            }
        }

        EmployeeEntity issuerEmployee = employeeRepository.findByUserId(access.userId()).orElse(null);
        WaybillEntity waybill = new WaybillEntity();
        waybill.setWaybillNo(numbers.next(DocumentType.WAYBILL));
        waybill.setRequisitionId(r.getId());
        waybill.setBranchId(r.getBranchId());
        waybill.setStoreId(store.getId());
        waybill.setDepartmentId(r.getDepartmentId());
        waybill.setIssuedBy(access.userId());
        waybill.setIssuedByName(access.userName());
        waybill.setIssuedByStaffNo(issuerEmployee == null ? null : issuerEmployee.getEmployeeNumber());
        waybill.setIssuedAt(Instant.now());
        waybill.setRecipientUserId(recipient.getId());
        waybill.setRecipientName(recipient.getName());
        waybill.setRecipientStaffNo(lookups.staffNumber(recipient.getId()));
        waybill.setNotes(Texts.trimToNull(request.notes()));
        waybill.setRequestKey(key);

        int defaultDays = settings.current().getDefaultReturnDays();
        int lineNo = 1;
        for (RequisitionItemEntity row : r.getLines()) {
            BigDecimal qty = quantities.get(row.getId());
            if (qty == null) continue;
            StoreItemEntity item = row.getItem();
            WaybillItemEntity wi = new WaybillItemEntity();
            wi.setRequisitionItemId(row.getId());
            wi.setLineNo(lineNo++);
            wi.setItemId(item.getId());
            wi.setItemCode(item.getSku());
            wi.setItemName(item.getName());
            wi.setCategoryName(item.getCategory().getName());
            wi.setUnitCode(item.getBaseUnit().getCode());
            wi.setClassification(row.getClassification());
            wi.setQtyRequested(row.getRequestedQty());
            wi.setQtyApproved(row.getApprovedQty());
            wi.setQtyIssued(qty);
            wi.setUnitCost(item.getCostPrice());
            if (row.getClassification() == IssueClassification.RETURNABLE) {
                LocalDate due = wanted.get(row.getId()).expectedReturnDate();
                if (due == null) due = row.getExpectedReturnDate();
                if (due == null) due = today.plusDays(item.getDefaultReturnDays() != null ? item.getDefaultReturnDays() : defaultDays);
                if (due.isBefore(today)) {
                    throw new ApiException(400, "The expected return date of " + item.getName() + " cannot be in the past");
                }
                wi.setExpectedReturnDate(due);
            }
            waybill.addItem(wi);
        }
        if (kitchenSupply != null) {
            kitchenSupply.assertKitchenReceiver(waybill, recipient.getId(), recipient.getName());
        }
        waybill.setDocumentStatus(settings.current().isRequireSignedWaybill()
                ? WaybillDocumentStatus.AWAITING_SIGNED_COPY : WaybillDocumentStatus.NOT_REQUIRED);
        waybillRepository.saveAndFlush(waybill);

        for (WaybillItemEntity wi : waybill.getItems()) {
            RequisitionItemEntity row = lines.get(wi.getRequisitionItemId());
            StoreBalanceEntity balance = balances.get(wi.getItemId());
            StockLedgerService.Posting posting = new StockLedgerService.Posting(MovementType.STOCK_ISSUED, "WAYBILL", waybill.getId(),
                    waybill.getWaybillNo(), r.getDepartmentId(), "Issued to " + recipient.getName() + " for " + r.getRequisitionNo(),
                    access.userId());
            if (wi.getClassification() == IssueClassification.RETURNABLE) {
                ledger.shift(store, balance, StockState.AVAILABLE, StockState.ON_LOAN, wi.getQtyIssued(), wi.getUnitCost(), posting);
                ReturnObligationEntity obligation = new ReturnObligationEntity();
                obligation.setWaybillItemId(wi.getId());
                obligation.setWaybillId(waybill.getId());
                obligation.setRequisitionId(r.getId());
                obligation.setItemId(wi.getItemId());
                obligation.setStoreId(store.getId());
                obligation.setBranchId(r.getBranchId());
                obligation.setDepartmentId(r.getDepartmentId());
                obligation.setRecipientUserId(recipient.getId());
                obligation.setQtyIssued(wi.getQtyIssued());
                obligation.setExpectedReturnDate(wi.getExpectedReturnDate());
                obligation.recompute();
                obligationRepository.save(obligation);
            } else {
                ledger.post(store, balance, StockState.AVAILABLE, wi.getQtyIssued().negate(), wi.getUnitCost(), posting);
            }
            row.setIssuedQty(row.getIssuedQty().add(wi.getQtyIssued()));
        }
        if (anyCancel) {
            for (IssueLine line : wanted.values()) {
                RequisitionItemEntity row = lines.get(line.lineId());
                if (line.cancelRest() && row.remaining().signum() > 0) {
                    row.setCancelledQty(row.getCancelledQty().add(row.remaining()));
                }
            }
        }
        r.setStatus(RequisitionService.statusAfterIssue(r));
        requisitionRepository.saveAndFlush(r);

        history.record(RequisitionService.DOC, r.getId(), "ISSUED", access.userId(), waybill.getWaybillNo()
                + (shortfall == null ? "" : " — rest not issued: " + shortfall));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("waybill", waybill.getWaybillNo());
        meta.put("requisition", r.getRequisitionNo());
        meta.put("recipient", recipient.getName());
        meta.put("lines", waybill.getItems().size());
        if (shortfall != null) meta.put("shortfallReason", shortfall);
        audit.log(access.userId(), AuditAction.STORE_STOCK_ISSUED, "StoreWaybill", waybill.getId(), meta);
        notifier.issued(r, waybill, waybill.getDocumentStatus() == WaybillDocumentStatus.AWAITING_SIGNED_COPY, access.userId());
        requisitions.refreshCompletion(access.userId(), r);
        return waybill.getId();
    }

    /** The person who will sign: by default the requester. Never the storekeeper issuing, so nobody signs for themselves. */
    private com.restaurantmanager.core.store.kitchen.KitchenSupplyService kitchenSupply;
    private com.restaurantmanager.core.store.common.StoreNotifier notifier;

    @org.springframework.beans.factory.annotation.Autowired
    void setNotifier(com.restaurantmanager.core.store.common.StoreNotifier notifier) {
        this.notifier = notifier;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setKitchenSupply(com.restaurantmanager.core.store.kitchen.KitchenSupplyService kitchenSupply) {
        this.kitchenSupply = kitchenSupply;
    }

    private UserEntity recipient(StoreAccess access, RequisitionEntity r, UUID requested) {
        UUID id = requested == null ? r.getRequestedBy() : requested;
        if (access.isSelf(id)) {
            throw new ApiException(400, "The person receiving the items must be someone other than the storekeeper issuing them");
        }
        UserEntity user = userRepository.findById(id).orElseThrow(() -> new ApiException(404, "Recipient not found"));
        if (!user.isActive() || !STAFF.contains(user.getRole())) {
            throw new ApiException(400, "The recipient must be an active staff account");
        }
        EmployeeEntity employee = employeeRepository.findByUserId(user.getId()).orElse(null);
        if (employee != null && employee.getDepartment() != null && !employee.getDepartment().getId().equals(r.getDepartmentId())) {
            throw new ApiException(400, user.getName() + " works in " + employee.getDepartment().getName()
                    + ", not the requesting department");
        }
        return user;
    }

    // ------------------------------------------------------------ DTOs

    /**
     * {@code cancelRest}: issue what is given and cancel the rest of that line (e.g. out of stock); needs
     * {@code shortfallReason}. Lines left out stay open for a later issue.
     */
    public record IssueLine(@NotNull UUID lineId, BigDecimal quantity, LocalDate expectedReturnDate, boolean cancelRest) {}

    public record IssueRequest(@NotBlank @Size(max = 80) String requestKey, UUID recipientUserId,
                               @NotEmpty List<@Valid IssueLine> lines, @Size(max = 500) String shortfallReason,
                               @Size(max = 1000) String notes, Long version) {}
}
