package com.restaurantmanager.core.store.requisition;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.org.DepartmentEntity;
import com.restaurantmanager.core.hr.org.DepartmentRepository;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.IssueClassification;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.catalog.StoreItemRepository;
import com.restaurantmanager.core.store.common.ApprovalHistoryService;
import com.restaurantmanager.core.store.common.ApprovalMode;
import com.restaurantmanager.core.store.common.DocumentNumberService;
import com.restaurantmanager.core.store.common.DocumentType;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.common.Quantities;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.store.common.StoreLookups;
import com.restaurantmanager.core.store.common.StoreSettingsService;
import com.restaurantmanager.core.store.common.Texts;
import com.restaurantmanager.core.store.ledger.StoreBalanceEntity;
import com.restaurantmanager.core.store.ledger.StoreBalanceRepository;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.location.StoreLocationService;
import com.restaurantmanager.core.store.waybill.WaybillEntity;
import com.restaurantmanager.core.store.waybill.WaybillRepository;
import com.restaurantmanager.core.store.waybill.WaybillStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Department requisitions from creation to approval. Issuing against an approved requisition is
 * {@link com.restaurantmanager.core.store.waybill.IssueService}'s job: nothing here moves stock.
 */
@Service
public class RequisitionService {
    public static final String DOC = "REQUISITION";

    private final RequisitionRepository repository;
    private final StoreItemRepository itemRepository;
    private final DepartmentRepository departmentRepository;
    private final StoreBalanceRepository balanceRepository;
    private final StoreLocationService locations;
    private final DocumentNumberService numbers;
    private final StoreSettingsService settings;
    private final ApprovalHistoryService history;
    private final StoreLookups lookups;
    private final StoreAuditService audit;
    private final WaybillRepository waybills;
    private final ZoneId zone;
    private com.restaurantmanager.core.store.common.StoreNotifier notifier;

    @org.springframework.beans.factory.annotation.Autowired
    void setNotifier(com.restaurantmanager.core.store.common.StoreNotifier notifier) {
        this.notifier = notifier;
    }

    public RequisitionService(RequisitionRepository repository, StoreItemRepository itemRepository,
                              DepartmentRepository departmentRepository, StoreBalanceRepository balanceRepository,
                              StoreLocationService locations, DocumentNumberService numbers, StoreSettingsService settings,
                              ApprovalHistoryService history, StoreLookups lookups, StoreAuditService audit,
                              WaybillRepository waybills, @Value("${app.timezone:Africa/Accra}") String timezone) {
        this.repository = repository;
        this.itemRepository = itemRepository;
        this.departmentRepository = departmentRepository;
        this.balanceRepository = balanceRepository;
        this.locations = locations;
        this.numbers = numbers;
        this.settings = settings;
        this.history = history;
        this.lookups = lookups;
        this.audit = audit;
        this.waybills = waybills;
        this.zone = ZoneId.of(timezone);
    }

    public LocalDate today() {
        return LocalDate.now(zone);
    }

    public ZoneId zone() {
        return zone;
    }

    // ------------------------------------------------------------ visibility

    /** Requesters see their own; department managers their department's; approvers, storekeepers and auditors all in their branches. */
    public boolean canView(StoreAccess access, RequisitionEntity r) {
        if (access.isSelf(r.getRequestedBy())) {
            return true;
        }
        if (!access.canSeeBranch(r.getBranchId())) {
            return false;
        }
        if (access.has(StorePermission.REQUISITION_VIEW_ALL) || access.has(StorePermission.REQUISITION_APPROVE)
                || access.has(StorePermission.ISSUE) || access.has(StorePermission.AUDIT_VIEW)) {
            return true;
        }
        return access.has(StorePermission.REQUISITION_ENDORSE) && Objects.equals(access.departmentId(), r.getDepartmentId());
    }

    @Transactional(readOnly = true)
    public RequisitionEntity visible(StoreAccess access, UUID id) {
        RequisitionEntity r = repository.findById(id).orElseThrow(() -> new ApiException(404, "Requisition not found"));
        if (!canView(access, r)) {
            throw new ApiException(404, "Requisition not found");
        }
        return r;
    }

    // ------------------------------------------------------------ create / edit

    @Transactional
    public RequisitionDetail create(StoreAccess access, RequisitionRequest request) {
        access.require(StorePermission.REQUISITION_CREATE);
        RequisitionEntity r = new RequisitionEntity();
        r.setRequisitionNo(numbers.next(DocumentType.REQUISITION));
        r.setRequestedBy(access.userId());
        apply(access, r, request);
        repository.saveAndFlush(r);
        history.record(DOC, r.getId(), "CREATED", access.userId(), null);
        auditChange(access, r, "created", null);
        auditOverrides(access, r);
        if (request.submit()) {
            submitInternal(access, r);
        }
        return detail(access, r);
    }

    @Transactional
    public RequisitionDetail update(StoreAccess access, UUID id, RequisitionRequest request) {
        RequisitionEntity r = visible(access, id);
        checkVersion(r, request.version());
        if (r.getStatus() != RequisitionStatus.DRAFT) {
            throw new ApiException(409, "Only a draft can be edited; this requisition is " + label(r.getStatus()));
        }
        if (!access.isSelf(r.getRequestedBy())) {
            throw new ApiException(403, "Only the person who raised this requisition can edit it");
        }
        apply(access, r, request);
        repository.saveAndFlush(r);
        auditChange(access, r, "edited", null);
        auditOverrides(access, r);
        if (request.submit()) {
            submitInternal(access, r);
        }
        return detail(access, r);
    }

    private void apply(StoreAccess access, RequisitionEntity r, RequisitionRequest request) {
        StoreEntity store = locations.visibleStore(access, request.storeId());
        if (!store.isActive()) {
            throw new ApiException(400, store.getName() + " is closed");
        }
        UUID departmentId = resolveDepartment(access, request.departmentId());
        DepartmentEntity department = departmentRepository.findById(departmentId)
                .orElseThrow(() -> new ApiException(404, "Department not found"));
        if (!department.isActive()) {
            throw new ApiException(400, department.getName() + " is archived");
        }
        if (department.getBranchId() != null && !department.getBranchId().equals(store.getBranchId())) {
            throw new ApiException(400, department.getName() + " belongs to another branch than " + store.getName());
        }
        if (!store.serves(departmentId)) {
            throw new ApiException(403, store.getName() + " does not serve " + department.getName());
        }
        LocalDate today = today();
        if (request.requiredDate() != null && request.requiredDate().isBefore(today)) {
            throw new ApiException(400, "The required date cannot be in the past");
        }
        r.setStoreId(store.getId());
        r.setBranchId(store.getBranchId());
        r.setDepartmentId(departmentId);
        r.setDestination(Texts.trimToNull(request.destination()));
        r.setRequiredDate(request.requiredDate());
        r.setPurpose(Texts.required(request.purpose(), "The purpose"));
        r.setNotes(Texts.trimToNull(request.notes()));

        Set<UUID> seen = new HashSet<>();
        Map<UUID, StoreItemEntity> items = new HashMap<>();
        itemRepository.findAllById(request.lines().stream().map(LineRequest::itemId).collect(Collectors.toSet()))
                .forEach(i -> items.put(i.getId(), i));
        if (!r.getLines().isEmpty()) {
            r.getLines().clear();
            repository.flush();
        }
        int lineNo = 1;
        for (LineRequest line : request.lines()) {
            if (!seen.add(line.itemId())) {
                throw new ApiException(400, "Each item may appear once on a requisition; change its quantity instead");
            }
            StoreItemEntity item = items.get(line.itemId());
            if (item == null) {
                throw new ApiException(404, "Item not found");
            }
            if (!item.isActive()) {
                throw new ApiException(400, item.getName() + " is inactive and cannot be requested");
            }
            RequisitionItemEntity row = new RequisitionItemEntity();
            row.setLineNo(lineNo++);
            row.setItem(item);
            row.setRequestedQty(Quantities.positive(line.quantity(), item.getBaseUnit(), "Quantity of " + item.getName()));
            IssueClassification classification = line.classification() == null ? item.getClassification() : line.classification();
            row.setClassification(classification);
            if (classification != item.getClassification()) {
                access.require(StorePermission.CLASSIFICATION_OVERRIDE);
                row.setClassificationOverridden(true);
                row.setOverrideReason(Texts.required(line.overrideReason(),
                        "A reason for treating " + item.getName() + " as " + label(classification)));
            }
            if (classification == IssueClassification.RETURNABLE && line.expectedReturnDate() != null) {
                if (line.expectedReturnDate().isBefore(today)) {
                    throw new ApiException(400, "The expected return date of " + item.getName() + " cannot be in the past");
                }
                row.setExpectedReturnDate(line.expectedReturnDate());
            }
            row.setNotes(Texts.trimToNull(line.notes()));
            r.addLine(row);
        }
    }

    private UUID resolveDepartment(StoreAccess access, UUID requested) {
        if (access.departmentId() != null) {
            if (requested != null && !requested.equals(access.departmentId())
                    && !access.has(StorePermission.REQUISITION_VIEW_ALL) && access.role() != Role.ADMIN) {
                throw new ApiException(403, "You can only request for your own department (" + access.departmentName() + ")");
            }
            return requested == null ? access.departmentId() : requested;
        }
        if (requested == null) {
            throw new ApiException(400, "Choose the department this requisition is for");
        }
        return requested;
    }

    // ------------------------------------------------------------ workflow

    @Transactional
    public RequisitionDetail submit(StoreAccess access, UUID id, Long version) {
        RequisitionEntity r = visible(access, id);
        checkVersion(r, version);
        submitInternal(access, r);
        return detail(access, r);
    }

    private void submitInternal(StoreAccess access, RequisitionEntity r) {
        if (r.getStatus() != RequisitionStatus.DRAFT) {
            throw new ApiException(409, "Only a draft can be submitted; this requisition is " + label(r.getStatus()));
        }
        if (!access.isSelf(r.getRequestedBy())) {
            throw new ApiException(403, "Only the person who raised this requisition can submit it");
        }
        if (r.getLines().isEmpty()) {
            throw new ApiException(400, "Add at least one item before submitting");
        }
        boolean endorse = settings.current().isRequireDepartmentEndorsement();
        // The approval mode is fixed now: changing the setting later does not move this requisition.
        r.setApprovalMode(settings.current().getRequisitionApprovalMode());
        r.setSubmittedAt(Instant.now());
        if (endorse) {
            r.setStatus(RequisitionStatus.SUBMITTED);
        }
        repository.saveAndFlush(r);
        history.record(DOC, r.getId(), "SUBMITTED", access.userId(), endorse ? "Waiting for department endorsement"
                : "Approval: " + r.getApprovalMode().label().toLowerCase());
        auditChange(access, r, "submitted", null);
        if (endorse) {
            notifier.awaitingEndorsement(r, access.userId());
        } else {
            routeForDecision(access, r);
        }
    }

    /**
     * After submission (and endorsement, when required): to the manager or the store for a decision, or, with no
     * additional approval, straight to the store as approved in full. The store still checks stock and issues.
     */
    private void routeForDecision(StoreAccess access, RequisitionEntity r) {
        if (r.getApprovalMode() == ApprovalMode.NONE) {
            for (RequisitionItemEntity line : r.getLines()) {
                line.setApprovedQty(line.getRequestedQty());
            }
            r.setStatus(RequisitionStatus.APPROVED);
            r.setApprovedAt(Instant.now());
            repository.saveAndFlush(r);
            history.record(DOC, r.getId(), "SENT_TO_STORE", access.userId(), "No additional approval needed: the store issues what it holds");
            auditChange(access, r, "sent to the store without approval", null);
            // no approval step: the store processes it, and nobody is asked to approve
            notifier.readyToIssue(r, false, access.userId());
        } else {
            r.setStatus(RequisitionStatus.PENDING_APPROVAL);
            repository.saveAndFlush(r);
            notifier.awaitingApproval(r, r.getApprovalMode() == ApprovalMode.MANAGER, access.userId());
        }
    }

    /** Whether this person may approve or reject this requisition, given the mode it was submitted under. */
    public static boolean mayDecide(StoreAccess access, RequisitionEntity r) {
        if (!access.has(StorePermission.REQUISITION_APPROVE) || !access.canSeeBranch(r.getBranchId())) {
            return false;
        }
        return r.getApprovalMode() != ApprovalMode.MANAGER || access.role() == Role.ADMIN || access.role() == Role.MANAGER;
    }

    private static void requireDecider(StoreAccess access, RequisitionEntity r) {
        access.require(StorePermission.REQUISITION_APPROVE);
        if (!mayDecide(access, r)) {
            throw new ApiException(403, r.getApprovalMode() == ApprovalMode.MANAGER
                    ? "This requisition needs a manager or administrator to approve it; the store cannot approve it"
                    : "You do not have permission to do this");
        }
    }

    @Transactional
    public RequisitionDetail endorse(StoreAccess access, UUID id, DecisionRequest request) {
        access.require(StorePermission.REQUISITION_ENDORSE);
        RequisitionEntity r = visible(access, id);
        checkVersion(r, request.version());
        if (r.getStatus() != RequisitionStatus.SUBMITTED) {
            throw new ApiException(409, "Only a submitted requisition can be endorsed; this one is " + label(r.getStatus()));
        }
        if (!Objects.equals(access.departmentId(), r.getDepartmentId()) && access.role() != Role.ADMIN
                && !access.has(StorePermission.REQUISITION_VIEW_ALL)) {
            throw new ApiException(403, "Only a manager of the requesting department can endorse it");
        }
        checkNotSelf(access, r.getRequestedBy(), "endorse");
        r.setEndorsedBy(access.userId());
        r.setEndorsedAt(Instant.now());
        if (r.getApprovalMode() == null) {
            r.setApprovalMode(settings.current().getRequisitionApprovalMode());
        }
        repository.saveAndFlush(r);
        history.record(DOC, r.getId(), "ENDORSED", access.userId(), request.comment());
        auditChange(access, r, "endorsed", request.comment());
        routeForDecision(access, r);
        return detail(access, r);
    }

    /** Approves with the quantities the approver allows (default: as requested). A line approved at 0 is refused. */
    @Transactional
    public RequisitionDetail approve(StoreAccess access, UUID id, ApprovalRequest request) {
        access.require(StorePermission.REQUISITION_APPROVE);
        RequisitionEntity r = visible(access, id);
        checkVersion(r, request.version());
        access.assertBranch(r.getBranchId());
        if (r.getStatus() != RequisitionStatus.PENDING_APPROVAL) {
            throw new ApiException(409, "Only a requisition pending approval can be approved; this one is " + label(r.getStatus()));
        }
        requireDecider(access, r);
        checkNotSelf(access, r.getRequestedBy(), "approve");
        Map<UUID, BigDecimal> approved = new HashMap<>();
        if (request.lines() != null) {
            for (ApprovalLine line : request.lines()) {
                approved.put(line.lineId(), line.approvedQuantity());
            }
        }
        BigDecimal total = BigDecimal.ZERO;
        for (RequisitionItemEntity line : r.getLines()) {
            BigDecimal qty = approved.containsKey(line.getId()) ? approved.remove(line.getId()) : line.getRequestedQty();
            qty = Quantities.nonNegative(qty, line.getItem().getBaseUnit(), "Approved quantity of " + line.getItem().getName());
            if (qty.compareTo(line.getRequestedQty()) > 0) {
                throw new ApiException(400, "You cannot approve more " + line.getItem().getName() + " than was requested");
            }
            if (r.getApprovalMode() == ApprovalMode.STORE && qty.signum() > 0) {
                // The store approves only what it can actually hand over.
                BigDecimal available = balanceRepository.findByStoreIdAndItemId(r.getStoreId(), line.getItem().getId())
                        .map(StoreBalanceEntity::getAvailable).orElse(BigDecimal.ZERO);
                if (qty.compareTo(available) > 0) {
                    throw new ApiException(400, "The store holds only " + Quantities.plain(available) + " " + line.getItem().getBaseUnit().getCode()
                            + " of " + line.getItem().getName() + ": approve no more than that");
                }
            }
            line.setApprovedQty(qty);
            total = total.add(qty);
        }
        if (!approved.isEmpty()) {
            throw new ApiException(400, "A line in the approval is not on this requisition");
        }
        if (total.signum() == 0) {
            throw new ApiException(400, "Nothing would be approved: reject the requisition instead");
        }
        r.setStatus(RequisitionStatus.APPROVED);
        r.setApprovedBy(access.userId());
        r.setApprovedAt(Instant.now());
        repository.saveAndFlush(r);
        history.record(DOC, r.getId(), "APPROVED", access.userId(), request.comment());
        auditChange(access, r, "approved", request.comment());
        notifier.approved(r, access.userId());
        notifier.readyToIssue(r, true, access.userId());
        return detail(access, r);
    }

    @Transactional
    public RequisitionDetail reject(StoreAccess access, UUID id, DecisionRequest request) {
        RequisitionEntity r = visible(access, id);
        checkVersion(r, request.version());
        String reason = Texts.required(request.comment(), "A reason for rejecting");
        if (r.getStatus() == RequisitionStatus.SUBMITTED) {
            if (!access.has(StorePermission.REQUISITION_ENDORSE) && !access.has(StorePermission.REQUISITION_APPROVE)) {
                throw new ApiException(403, "You do not have permission to do this");
            }
        } else if (r.getStatus() == RequisitionStatus.PENDING_APPROVAL) {
            requireDecider(access, r);
        } else {
            throw new ApiException(409, "Only a requisition waiting for a decision can be rejected; this one is " + label(r.getStatus()));
        }
        access.assertBranch(r.getBranchId());
        checkNotSelf(access, r.getRequestedBy(), "reject");
        r.setStatus(RequisitionStatus.REJECTED);
        r.setRejectedBy(access.userId());
        r.setRejectedAt(Instant.now());
        r.setRejectionReason(reason);
        repository.saveAndFlush(r);
        history.record(DOC, r.getId(), "REJECTED", access.userId(), reason);
        auditChange(access, r, "rejected", reason);
        notifier.rejected(r, access.userId());
        return detail(access, r);
    }

    /** Before anything is issued: the requester or an approver may cancel. */
    @Transactional
    public RequisitionDetail cancel(StoreAccess access, UUID id, DecisionRequest request) {
        RequisitionEntity r = visible(access, id);
        checkVersion(r, request.version());
        String reason = Texts.required(request.comment(), "A reason for cancelling");
        boolean nothingIssued = r.getLines().stream().allMatch(l -> l.getIssuedQty().signum() == 0);
        if (!nothingIssued || r.getStatus() == RequisitionStatus.PARTIALLY_ISSUED) {
            throw new ApiException(409, "Stock has already been issued on this requisition: close the remaining quantities instead");
        }
        if (!RequisitionStatus.OPEN.contains(r.getStatus())) {
            throw new ApiException(409, "This requisition is " + label(r.getStatus()) + " and cannot be cancelled");
        }
        boolean requester = access.isSelf(r.getRequestedBy());
        boolean approver = access.has(StorePermission.REQUISITION_APPROVE) && access.canSeeBranch(r.getBranchId());
        if (!requester && !approver) {
            throw new ApiException(403, "Only the requester or an approver can cancel this requisition");
        }
        r.setStatus(RequisitionStatus.CANCELLED);
        r.setCancelledBy(access.userId());
        r.setCancelledAt(Instant.now());
        r.setCancelReason(reason);
        repository.saveAndFlush(r);
        history.record(DOC, r.getId(), "CANCELLED", access.userId(), reason);
        auditChange(access, r, "cancelled", reason);
        return detail(access, r);
    }

    /** After a partial issue, cancels whatever was approved but will not be issued (e.g. out of stock), with a reason. */
    @Transactional
    public RequisitionDetail closeRemaining(StoreAccess access, UUID id, DecisionRequest request) {
        if (!access.has(StorePermission.ISSUE) && !access.has(StorePermission.REQUISITION_APPROVE)) {
            throw new ApiException(403, "You do not have permission to do this");
        }
        RequisitionEntity r = repository.lockById(id).orElseThrow(() -> new ApiException(404, "Requisition not found"));
        if (!canView(access, r)) {
            throw new ApiException(404, "Requisition not found");
        }
        checkVersion(r, request.version());
        access.assertBranch(r.getBranchId());
        String reason = Texts.required(request.comment(), "A reason for closing the remaining quantities");
        if (r.getStatus() != RequisitionStatus.PARTIALLY_ISSUED) {
            throw new ApiException(409, "Only a partly issued requisition has remaining quantities to close");
        }
        for (RequisitionItemEntity line : r.getLines()) {
            BigDecimal rest = line.remaining();
            if (rest.signum() > 0) {
                line.setCancelledQty(line.getCancelledQty().add(rest));
            }
        }
        r.setStatus(RequisitionStatus.ISSUED);
        repository.saveAndFlush(r);
        history.record(DOC, r.getId(), "REMAINDER_CLOSED", access.userId(), reason);
        auditChange(access, r, "remainder closed", reason);
        refreshCompletion(access.userId(), r);
        return detail(access, r);
    }

    /**
     * A fully issued requisition is COMPLETED once every waybill on it (not reversed) is settled on paper: its signed copy
     * accepted, completed with a documented exception, or (when no copy was required) signed digitally. Until then it
     * stays ISSUED, so it cannot be closed while signed documentation is outstanding.
     */
    public void refreshCompletion(UUID actorId, RequisitionEntity r) {
        if (r.getStatus() != RequisitionStatus.ISSUED) return;
        var list = waybills.findByRequisitionIdOrderByIssuedAtAsc(r.getId()).stream()
                .filter(w -> w.getStatus() != WaybillStatus.REVERSED).toList();
        if (list.isEmpty() || !list.stream().allMatch(WaybillEntity::documented)) return;
        r.setStatus(RequisitionStatus.COMPLETED);
        r.setCompletedAt(Instant.now());
        repository.saveAndFlush(r);
        history.record(DOC, r.getId(), "COMPLETED", actorId, "Every waybill is signed and documented");
        notifier.completed(r, actorId);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("requisition", r.getRequisitionNo());
        meta.put("change", "completed");
        meta.put("status", r.getStatus().name());
        audit.log(actorId, AuditAction.STORE_REQUISITION_CHANGED, "StoreRequisition", r.getId(), meta);
    }

    /** Status after issues or reversals: everything settled = ISSUED; something issued = PARTIALLY_ISSUED; else APPROVED. */
    public static RequisitionStatus statusAfterIssue(RequisitionEntity r) {
        boolean allSettled = r.getLines().stream().allMatch(l -> l.remaining().signum() == 0);
        boolean anyIssued = r.getLines().stream().anyMatch(l -> l.getIssuedQty().signum() > 0);
        if (allSettled && anyIssued) return RequisitionStatus.ISSUED;
        if (allSettled) return RequisitionStatus.CANCELLED;
        return anyIssued ? RequisitionStatus.PARTIALLY_ISSUED : RequisitionStatus.APPROVED;
    }

    private void checkNotSelf(StoreAccess access, UUID requester, String verb) {
        if (!settings.current().isAllowSelfApproval() && access.isSelf(requester)) {
            throw new ApiException(403, "You cannot " + verb + " your own requisition: another authorised person must do it");
        }
    }

    private static void checkVersion(RequisitionEntity r, Long version) {
        if (version != null && version != r.getVersion()) {
            throw new ApiException(409, "This requisition changed since you opened it. Reload it and try again");
        }
    }

    public void auditChange(StoreAccess access, RequisitionEntity r, String change, String comment) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("number", r.getRequisitionNo());
        meta.put("change", change);
        meta.put("status", r.getStatus().name());
        if (comment != null && !comment.isBlank()) meta.put("comment", comment.trim());
        audit.log(access.userId(), AuditAction.STORE_REQUISITION_CHANGED, "StoreRequisition", r.getId(), meta);
    }

    private void auditOverrides(StoreAccess access, RequisitionEntity r) {
        for (RequisitionItemEntity line : r.getLines()) {
            if (line.isClassificationOverridden()) {
                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("scope", "requisition line");
                meta.put("requisition", r.getRequisitionNo());
                meta.put("sku", line.getItem().getSku());
                meta.put("from", line.getItem().getClassification().name());
                meta.put("to", line.getClassification().name());
                meta.put("reason", line.getOverrideReason());
                audit.log(access.userId(), AuditAction.STORE_CLASSIFICATION_OVERRIDDEN, "StoreRequisition", r.getId(), meta);
            }
        }
    }

    public static String label(Enum<?> e) {
        return e.name().toLowerCase().replace('_', ' ');
    }

    // ------------------------------------------------------------ queries

    public record ListFilter(RequisitionStatus status, String scope, UUID storeId, UUID departmentId, UUID branchId,
                             String q, LocalDate from, LocalDate to) {}

    /** {@code scope}: "mine" (raised by me), "approvals" (waiting for my decision), "issue" (ready to issue), or all I may see. */
    @Transactional(readOnly = true)
    public PageResult<RequisitionSummary> list(StoreAccess access, ListFilter f, Integer page, Integer size) {
        PageResult<RequisitionEntity> slice = PageResult.of(filtered(access, f), page, size);
        return new PageResult<>(summaries(slice.items()), slice.page(), slice.size(), slice.total());
    }

    /** Every requisition the user may see that matches the filter, newest first. */
    @Transactional(readOnly = true)
    public List<RequisitionEntity> filtered(StoreAccess access, ListFilter f) {
        String q = f.q() == null ? null : f.q().trim().toLowerCase();
        return repository.findAllByOrderByCreatedAtDesc().stream()
                .filter(r -> canView(access, r))
                .filter(r -> f.status() == null || r.getStatus() == f.status())
                .filter(r -> f.storeId() == null || f.storeId().equals(r.getStoreId()))
                .filter(r -> f.departmentId() == null || f.departmentId().equals(r.getDepartmentId()))
                .filter(r -> f.branchId() == null || f.branchId().equals(r.getBranchId()))
                .filter(r -> f.from() == null || !r.getCreatedAt().atZone(zone).toLocalDate().isBefore(f.from()))
                .filter(r -> f.to() == null || !r.getCreatedAt().atZone(zone).toLocalDate().isAfter(f.to()))
                .filter(r -> scopeMatches(access, r, f.scope()))
                .filter(r -> q == null || q.isEmpty() || r.getRequisitionNo().toLowerCase().contains(q)
                        || Texts.containsIgnoreCase(r.getPurpose(), q))
                .toList();
    }

    private boolean scopeMatches(StoreAccess access, RequisitionEntity r, String scope) {
        if (scope == null || scope.isBlank() || scope.equals("all")) return true;
        return switch (scope) {
            case "mine" -> access.isSelf(r.getRequestedBy());
            case "approvals" -> (r.getStatus() == RequisitionStatus.PENDING_APPROVAL && mayDecide(access, r))
                    || (r.getStatus() == RequisitionStatus.SUBMITTED && access.has(StorePermission.REQUISITION_ENDORSE)
                    && (Objects.equals(access.departmentId(), r.getDepartmentId()) || access.role() == Role.ADMIN
                    || access.has(StorePermission.REQUISITION_VIEW_ALL)));
            case "issue" -> RequisitionStatus.ISSUABLE.contains(r.getStatus()) && access.has(StorePermission.ISSUE);
            default -> true;
        };
    }

    @Transactional(readOnly = true)
    public List<RequisitionSummary> summaries(List<RequisitionEntity> rows) {
        Map<UUID, String> departments = lookups.departmentNames();
        Map<UUID, String> branches = lookups.branchNames();
        Map<UUID, String> people = lookups.userNames(rows.stream().map(RequisitionEntity::getRequestedBy).toList());
        Map<UUID, String> stores = new HashMap<>();
        rows.forEach(r -> stores.computeIfAbsent(r.getStoreId(), sid -> locations.store(sid).getName()));
        return rows.stream().map(r -> new RequisitionSummary(r.getId(), r.getRequisitionNo(), r.getStatus(), r.getStoreId(),
                stores.get(r.getStoreId()), r.getBranchId(), branches.get(r.getBranchId()), r.getDepartmentId(),
                departments.get(r.getDepartmentId()), r.getRequestedBy(), people.get(r.getRequestedBy()), r.getPurpose(),
                r.getRequiredDate(), r.getLines().size(),
                r.getLines().stream().anyMatch(l -> l.getClassification() == IssueClassification.RETURNABLE),
                r.getCreatedAt(), r.getSubmittedAt(), r.getApprovalMode() == null ? null : r.getApprovalMode().name(),
                stage(r), r.getCompletedAt())).toList();
    }

    /** Where the requisition is waiting, in words, taking its approval mode into account. */
    public static String stage(RequisitionEntity r) {
        return switch (r.getStatus()) {
            case DRAFT -> "Draft";
            case SUBMITTED -> "Pending department endorsement";
            case PENDING_APPROVAL -> r.getApprovalMode() == ApprovalMode.STORE ? "Pending store review"
                    : r.getApprovalMode() == ApprovalMode.MANAGER ? "Pending manager approval" : "Pending approval";
            case APPROVED -> "Pending issue";
            case PARTIALLY_ISSUED -> "Partially issued";
            case ISSUED -> "Issued";
            case COMPLETED -> "Completed";
            case REJECTED -> "Rejected";
            case CANCELLED -> "Cancelled";
        };
    }

    @Transactional(readOnly = true)
    public RequisitionDetail detail(StoreAccess access, UUID id) {
        return detail(access, visible(access, id));
    }

    @Transactional(readOnly = true)
    public RequisitionDetail detail(StoreAccess access, RequisitionEntity r) {
        StoreEntity store = locations.store(r.getStoreId());
        Map<UUID, BigDecimal> available = new HashMap<>();
        for (RequisitionItemEntity l : r.getLines()) {
            available.put(l.getItem().getId(), balanceRepository.findByStoreIdAndItemId(store.getId(), l.getItem().getId())
                    .map(StoreBalanceEntity::getAvailable).orElse(BigDecimal.ZERO));
        }
        Set<UUID> people = new HashSet<>();
        people.add(r.getRequestedBy());
        people.add(r.getEndorsedBy());
        people.add(r.getApprovedBy());
        people.add(r.getRejectedBy());
        people.add(r.getCancelledBy());
        Map<UUID, String> names = lookups.userNames(people);
        boolean requester = access.isSelf(r.getRequestedBy());
        boolean selfBlocked = requester && !settings.current().isAllowSelfApproval();
        boolean nothingIssued = r.getLines().stream().allMatch(l -> l.getIssuedQty().signum() == 0);
        boolean approver = mayDecide(access, r);
        boolean endorser = access.has(StorePermission.REQUISITION_ENDORSE) && (Objects.equals(access.departmentId(), r.getDepartmentId())
                || access.role() == Role.ADMIN || access.has(StorePermission.REQUISITION_VIEW_ALL));
        RequisitionStatus s = r.getStatus();
        Actions actions = new Actions(
                s == RequisitionStatus.DRAFT && requester,
                s == RequisitionStatus.DRAFT && requester,
                s == RequisitionStatus.SUBMITTED && endorser && !selfBlocked,
                s == RequisitionStatus.PENDING_APPROVAL && approver && !selfBlocked,
                ((s == RequisitionStatus.PENDING_APPROVAL && approver)
                        || (s == RequisitionStatus.SUBMITTED && (access.has(StorePermission.REQUISITION_ENDORSE) || approver))) && !selfBlocked,
                nothingIssued && RequisitionStatus.OPEN.contains(s) && s != RequisitionStatus.PARTIALLY_ISSUED && (requester || approver),
                RequisitionStatus.ISSUABLE.contains(s) && access.has(StorePermission.ISSUE) && access.canOperate(store) && store.isActive(),
                s == RequisitionStatus.PARTIALLY_ISSUED && (access.has(StorePermission.ISSUE) || approver));
        List<LineView> lines = r.getLines().stream().map(l -> new LineView(l.getId(), l.getLineNo(), l.getItem().getId(),
                l.getItem().getSku(), l.getItem().getName(), l.getItem().getCategory().getName(), l.getItem().getBaseUnit().getCode(),
                l.getItem().getBaseUnit().isAllowsDecimal(), l.getRequestedQty(), l.getApprovedQty(), l.getIssuedQty(),
                l.getCancelledQty(), l.remaining(), l.getClassification(), l.isClassificationOverridden(), l.getOverrideReason(),
                l.getExpectedReturnDate(), l.getNotes(), available.get(l.getItem().getId()),
                l.getItem().getDefaultReturnDays())).toList();
        return new RequisitionDetail(summaries(List.of(r)).get(0), r.getDestination(), r.getNotes(),
                r.getEndorsedBy(), names.get(r.getEndorsedBy()), r.getEndorsedAt(),
                r.getApprovedBy(), names.get(r.getApprovedBy()), r.getApprovedAt(),
                r.getRejectedBy(), names.get(r.getRejectedBy()), r.getRejectedAt(), r.getRejectionReason(),
                r.getCancelledBy(), names.get(r.getCancelledBy()), r.getCancelledAt(), r.getCancelReason(),
                lines, history.history(DOC, r.getId()), actions, settings.current().getDefaultReturnDays(), r.getVersion());
    }

    // ------------------------------------------------------------ DTOs

    public record LineRequest(@NotNull UUID itemId, @NotNull BigDecimal quantity, IssueClassification classification,
                              @Size(max = 500) String overrideReason, LocalDate expectedReturnDate,
                              @Size(max = 500) String notes) {}

    public record RequisitionRequest(@NotNull UUID storeId, UUID departmentId, @Size(max = 160) String destination,
                                     LocalDate requiredDate, @Size(max = 500) String purpose, @Size(max = 2000) String notes,
                                     @NotEmpty List<@Valid LineRequest> lines, boolean submit, Long version) {}

    public record DecisionRequest(@Size(max = 500) String comment, Long version) {}

    public record ApprovalLine(@NotNull UUID lineId, @NotNull BigDecimal approvedQuantity) {}

    public record ApprovalRequest(List<@Valid ApprovalLine> lines, @Size(max = 500) String comment, Long version) {}

    public record RequisitionSummary(UUID id, String number, RequisitionStatus status, UUID storeId, String storeName,
                                     UUID branchId, String branchName, UUID departmentId, String departmentName,
                                     UUID requestedById, String requestedByName, String purpose, LocalDate requiredDate,
                                     int lineCount, boolean hasReturnables, Instant createdAt, Instant submittedAt,
                                     String approvalMode, String stage, Instant completedAt) {}

    public record LineView(UUID id, int lineNo, UUID itemId, String sku, String itemName, String categoryName, String unitCode,
                           boolean decimalUnit, BigDecimal requestedQty, BigDecimal approvedQty, BigDecimal issuedQty,
                           BigDecimal cancelledQty, BigDecimal remainingQty, IssueClassification classification,
                           boolean classificationOverridden, String overrideReason, LocalDate expectedReturnDate,
                           String notes, BigDecimal availableInStore, Integer itemReturnDays) {}

    public record Actions(boolean edit, boolean submit, boolean endorse, boolean approve, boolean reject, boolean cancel,
                          boolean issue, boolean closeRemaining) {}

    public record RequisitionDetail(RequisitionSummary summary, String destination, String notes,
                                    UUID endorsedById, String endorsedByName, Instant endorsedAt,
                                    UUID approvedById, String approvedByName, Instant approvedAt,
                                    UUID rejectedById, String rejectedByName, Instant rejectedAt, String rejectionReason,
                                    UUID cancelledById, String cancelledByName, Instant cancelledAt, String cancelReason,
                                    List<LineView> lines, List<ApprovalHistoryService.Step> history, Actions actions,
                                    int defaultReturnDays, long version) {}
}
