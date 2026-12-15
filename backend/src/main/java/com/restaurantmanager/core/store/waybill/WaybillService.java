package com.restaurantmanager.core.store.waybill;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.IssueClassification;
import com.restaurantmanager.core.inventory.InventoryService.SupplyLine;
import com.restaurantmanager.core.store.common.ApprovalHistoryService;
import com.restaurantmanager.core.store.document.StoreDocumentEntity;
import com.restaurantmanager.core.store.document.StoreDocumentEntity.OwnerType;
import com.restaurantmanager.core.store.document.StoreDocumentService;
import com.restaurantmanager.core.store.kitchen.KitchenSupplyService;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.store.common.StoreLookups;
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
import com.restaurantmanager.core.store.returns.ObligationStatus;
import com.restaurantmanager.core.store.returns.ReturnObligationEntity;
import com.restaurantmanager.core.store.returns.ReturnObligationRepository;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Waybills after issue: viewing, the recipient's acknowledgement and signature, printing and reprinting (which never
 * moves stock), and reversing a waybill that was never signed. A signed waybill is never changed: corrections go
 * through returns and write-offs, which reference it.
 */
@Service
public class WaybillService {
    public static final String PRODUCT = "KENVO Restaurant Management System";
    public static final String ACKNOWLEDGEMENT = "I acknowledge receipt of the items listed above and accept responsibility "
            + "for the return of all items designated as returnable.";
    public static final String NON_RETURNABLE_NOTE = "Items marked NON-RETURNABLE are issued for consumption by the receiving "
            + "department and create no return obligation.";
    public static final String RETURNABLE_NOTE = "Items marked RETURNABLE remain store property and must be returned in good "
            + "condition by the expected return date shown.";

    private final WaybillRepository waybillRepository;
    private final WaybillSignatureRepository signatureRepository;
    private final ReturnObligationRepository obligationRepository;
    private final RequisitionRepository requisitionRepository;
    private final RequisitionService requisitions;
    private final StockLedgerService ledger;
    private final StoreLocationService locations;
    private final RecipientPinVerifier pinVerifier;
    private final ApprovalHistoryService history;
    private final StoreLookups lookups;
    private final StoreAuditService audit;
    private final KitchenSupplyService kitchen;
    private final com.restaurantmanager.core.profile.RestaurantProfileService profile;
    private final StoreDocumentService documents;

    public WaybillService(WaybillRepository waybillRepository, WaybillSignatureRepository signatureRepository,
                          ReturnObligationRepository obligationRepository, RequisitionRepository requisitionRepository,
                          RequisitionService requisitions, StockLedgerService ledger, StoreLocationService locations,
                          RecipientPinVerifier pinVerifier, ApprovalHistoryService history, StoreLookups lookups,
                          StoreAuditService audit, KitchenSupplyService kitchen,
                          com.restaurantmanager.core.profile.RestaurantProfileService profile, StoreDocumentService documents) {
        this.waybillRepository = waybillRepository;
        this.signatureRepository = signatureRepository;
        this.obligationRepository = obligationRepository;
        this.requisitionRepository = requisitionRepository;
        this.requisitions = requisitions;
        this.ledger = ledger;
        this.locations = locations;
        this.pinVerifier = pinVerifier;
        this.history = history;
        this.lookups = lookups;
        this.audit = audit;
        this.kitchen = kitchen;
        this.profile = profile;
        this.documents = documents;
    }

    // ------------------------------------------------------------ visibility

    public boolean canView(StoreAccess access, WaybillEntity w) {
        if (access.isSelf(w.getRecipientUserId()) || access.isSelf(w.getIssuedBy())) {
            return true;
        }
        if (access.has(StorePermission.WAYBILL_VIEW) && access.canSeeBranch(w.getBranchId())) {
            return true;
        }
        RequisitionEntity r = requisitionRepository.findById(w.getRequisitionId()).orElse(null);
        return r != null && requisitions.canView(access, r);
    }

    @Transactional(readOnly = true)
    public WaybillEntity visible(StoreAccess access, UUID id) {
        WaybillEntity w = waybillRepository.findById(id).orElseThrow(() -> new ApiException(404, "Waybill not found"));
        if (!canView(access, w)) {
            throw new ApiException(404, "Waybill not found");
        }
        return w;
    }

    /** Recipient, issuer, the store's operators, approvers and auditors in its branch. */
    private boolean canSeeSignature(StoreAccess access, WaybillEntity w) {
        if (access.isSelf(w.getRecipientUserId()) || access.isSelf(w.getIssuedBy())) return true;
        if (!access.canSeeBranch(w.getBranchId())) return false;
        StoreEntity store = locations.store(w.getStoreId());
        return access.has(StorePermission.AUDIT_VIEW) || access.has(StorePermission.REQUISITION_APPROVE)
                || (access.has(StorePermission.ISSUE) && access.canOperate(store));
    }

    // ------------------------------------------------------------ queries

    public record ListFilter(WaybillStatus status, UUID storeId, UUID departmentId, UUID branchId, String q,
                             LocalDate from, LocalDate to, boolean mine, boolean returnablesOnly, WaybillDocumentStatus documentStatus) {
        public ListFilter(WaybillStatus status, UUID storeId, UUID departmentId, UUID branchId, String q,
                          LocalDate from, LocalDate to, boolean mine, boolean returnablesOnly) {
            this(status, storeId, departmentId, branchId, q, from, to, mine, returnablesOnly, null);
        }
    }

    @Transactional(readOnly = true)
    public PageResult<WaybillSummary> list(StoreAccess access, ListFilter f, Integer page, Integer size) {
        Map<UUID, RequisitionEntity> reqs = requisitionRepository.findAll().stream()
                .collect(Collectors.toMap(RequisitionEntity::getId, Function.identity()));
        PageResult<WaybillEntity> slice = PageResult.of(filtered(access, f, reqs), page, size);
        return new PageResult<>(summaries(slice.items(), reqs), slice.page(), slice.size(), slice.total());
    }

    @Transactional(readOnly = true)
    public List<WaybillSummary> all(StoreAccess access, ListFilter f) {
        Map<UUID, RequisitionEntity> reqs = requisitionRepository.findAll().stream()
                .collect(Collectors.toMap(RequisitionEntity::getId, Function.identity()));
        return summaries(filtered(access, f, reqs), reqs);
    }

    private List<WaybillEntity> filtered(StoreAccess access, ListFilter f, Map<UUID, RequisitionEntity> reqs) {
        String q = f.q() == null ? null : f.q().trim().toLowerCase();
        List<WaybillEntity> all = waybillRepository.findAllByOrderByIssuedAtDesc();
        Map<UUID, List<WaybillItemEntity>> itemsByWaybill = all.isEmpty() ? Map.of()
                : all.stream().collect(Collectors.toMap(WaybillEntity::getId, WaybillEntity::getItems));
        return all.stream()
                .filter(w -> access.isSelf(w.getRecipientUserId()) || access.isSelf(w.getIssuedBy())
                        || (access.has(StorePermission.WAYBILL_VIEW) && access.canSeeBranch(w.getBranchId()))
                        || (reqs.containsKey(w.getRequisitionId()) && requisitions.canView(access, reqs.get(w.getRequisitionId()))))
                .filter(w -> f.documentStatus() == null || w.getDocumentStatus() == f.documentStatus())
                .filter(w -> !f.mine() || access.isSelf(w.getRecipientUserId()))
                .filter(w -> f.status() == null || w.getStatus() == f.status())
                .filter(w -> f.storeId() == null || f.storeId().equals(w.getStoreId()))
                .filter(w -> f.departmentId() == null || f.departmentId().equals(w.getDepartmentId()))
                .filter(w -> f.branchId() == null || f.branchId().equals(w.getBranchId()))
                .filter(w -> f.from() == null || !w.getIssuedAt().atZone(requisitions.zone()).toLocalDate().isBefore(f.from()))
                .filter(w -> f.to() == null || !w.getIssuedAt().atZone(requisitions.zone()).toLocalDate().isAfter(f.to()))
                .filter(w -> !f.returnablesOnly() || itemsByWaybill.get(w.getId()).stream()
                        .anyMatch(i -> i.getClassification() == IssueClassification.RETURNABLE))
                .filter(w -> q == null || q.isEmpty() || w.getWaybillNo().toLowerCase().contains(q)
                        || Texts.containsIgnoreCase(w.getRecipientName(), q)
                        || (reqs.containsKey(w.getRequisitionId()) && reqs.get(w.getRequisitionId()).getRequisitionNo().toLowerCase().contains(q)))
                .toList();
    }

    List<WaybillSummary> summaries(List<WaybillEntity> rows, Map<UUID, RequisitionEntity> reqs) {
        Map<UUID, String> departments = lookups.departmentNames();
        Map<UUID, String> stores = new java.util.HashMap<>();
        rows.forEach(w -> stores.computeIfAbsent(w.getStoreId(), id -> locations.store(id).getName()));
        Map<UUID, List<ReturnObligationEntity>> obligations = rows.isEmpty() ? Map.of()
                : obligationRepository.findByWaybillIdIn(rows.stream().map(WaybillEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(ReturnObligationEntity::getWaybillId));
        return rows.stream().map(w -> {
            List<ReturnObligationEntity> obs = obligations.getOrDefault(w.getId(), List.of());
            BigDecimal outstanding = obs.stream().filter(ReturnObligationEntity::open)
                    .map(ReturnObligationEntity::getQtyOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
            RequisitionEntity r = reqs.get(w.getRequisitionId());
            return new WaybillSummary(w.getId(), w.getWaybillNo(), w.getStatus(), w.getRequisitionId(),
                    r == null ? null : r.getRequisitionNo(), w.getStoreId(), stores.get(w.getStoreId()), w.getDepartmentId(),
                    departments.get(w.getDepartmentId()), w.getIssuedByName(), w.getIssuedAt(), w.getRecipientUserId(),
                    w.getRecipientName(), w.getAcknowledgedAt(), w.getItems().size(),
                    (int) w.getItems().stream().filter(i -> i.getClassification() == IssueClassification.RETURNABLE).count(),
                    outstanding, w.getPrintCount(), w.getDocumentStatus());
        }).toList();
    }

    @Transactional(readOnly = true)
    public WaybillDocument document(StoreAccess access, UUID id) {
        return document(access, visible(access, id));
    }

    WaybillDocument document(StoreAccess access, WaybillEntity w) {
        RequisitionEntity r = requisitionRepository.findById(w.getRequisitionId()).orElseThrow();
        StoreEntity store = locations.store(w.getStoreId());
        Map<UUID, ReturnObligationEntity> obligations = obligationRepository.findByWaybillId(w.getId()).stream()
                .collect(Collectors.toMap(ReturnObligationEntity::getWaybillItemId, Function.identity()));
        List<WaybillLine> lines = w.getItems().stream().map(i -> {
            ReturnObligationEntity o = obligations.get(i.getId());
            return new WaybillLine(i.getLineNo(), i.getItemId(), i.getItemCode(), i.getItemName(), i.getCategoryName(),
                    i.getUnitCode(), i.getClassification(), i.getQtyRequested(), i.getQtyApproved(), i.getQtyIssued(),
                    i.getExpectedReturnDate(), o == null ? null : o.getQtyReturned(), o == null ? null : o.getQtyWrittenOff(),
                    o == null ? null : o.getQtyOutstanding(), o == null ? null : o.getId(), o == null ? null : o.getStatus(),
                    i.getUnitCost());
        }).toList();
        BigDecimal value = w.getItems().stream()
                .filter(i -> i.getUnitCost() != null)
                .map(i -> i.getQtyIssued().multiply(i.getUnitCost()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        boolean recipient = access.isSelf(w.getRecipientUserId());
        boolean pending = w.getStatus() == WaybillStatus.PENDING_ACKNOWLEDGEMENT;
        boolean live = w.getStatus() != WaybillStatus.REVERSED;
        WaybillDocumentStatus paper = w.getDocumentStatus();
        Actions actions = new Actions(
                pending && recipient,
                pending && !recipient && access.has(StorePermission.ISSUE) && access.canOperate(store),
                pending && paper != WaybillDocumentStatus.SIGNED_COPY_UPLOADED && paper != WaybillDocumentStatus.COMPLETED
                        && access.has(StorePermission.WAYBILL_REVERSE) && access.canSeeBranch(w.getBranchId()),
                w.getStatus() == WaybillStatus.ACKNOWLEDGED && canSeeSignature(access, w),
                live && paper == WaybillDocumentStatus.AWAITING_SIGNED_COPY && mayUpload(access, w),
                live && paper == WaybillDocumentStatus.SIGNED_COPY_UPLOADED && mayReview(access, w),
                live && (paper == WaybillDocumentStatus.AWAITING_SIGNED_COPY || paper == WaybillDocumentStatus.SIGNED_COPY_UPLOADED)
                        && access.has(StorePermission.WAYBILL_EXCEPTION) && access.canSeeBranch(w.getBranchId()));
        WaybillSignatureEntity signature = w.getStatus() == WaybillStatus.ACKNOWLEDGED
                ? signatureRepository.findByWaybillId(w.getId()).orElse(null) : null;
        Map<UUID, String> names = lookups.userNames(java.util.stream.Stream.of(w.getReversedBy(), w.getIssuedBy(), w.getCompletedBy())
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        return new WaybillDocument(w.getId(), w.getWaybillNo(), w.getStatus(), PRODUCT, profile.displayName(),
                w.getRequisitionId(), r.getRequisitionNo(), r.getPurpose(), w.getBranchId(), lookups.branchNames().get(w.getBranchId()),
                store.getId(), store.getCode(), store.getName(), w.getDepartmentId(), lookups.departmentNames().get(w.getDepartmentId()),
                w.getIssuedBy(), w.getIssuedByName(), w.getIssuedByStaffNo(), w.getIssuedAt(),
                w.getRecipientUserId(), w.getRecipientName(), w.getRecipientStaffNo(),
                w.getAcknowledgedAt(), w.getAcknowledgementMethod(), w.getContentHash(),
                signature == null ? null : signature.getSignerName(), signature == null ? null : signature.getSignedAt(),
                w.getReversedBy() == null ? null : names.get(w.getReversedBy()), w.getReversedAt(), w.getReversalReason(),
                w.getPrintCount(), w.getLastPrintedAt(), w.getNotes(), lines,
                (int) lines.stream().filter(l -> l.classification() == IssueClassification.RETURNABLE).count(),
                (int) lines.stream().filter(l -> l.classification() == IssueClassification.NON_RETURNABLE).count(),
                value, ACKNOWLEDGEMENT, RETURNABLE_NOTE, NON_RETURNABLE_NOTE,
                w.getStatus() == WaybillStatus.ACKNOWLEDGED ? kitchen.suppliedBy(w) : List.of(), actions, w.getVersion(),
                paper, w.getCompletedBy() == null ? null : names.get(w.getCompletedBy()), w.getCompletedAt(), w.getCompletionException(),
                documents.views(documents.of(OwnerType.WAYBILL, w.getId())));
    }

    // ------------------------------------------------------------ signed paper copy

    /** The recipient, the issuer, or anyone holding store.waybill.upload_signed in the branch. */
    private com.restaurantmanager.core.store.common.StoreNotifier notifier;

    @org.springframework.beans.factory.annotation.Autowired
    void setNotifier(com.restaurantmanager.core.store.common.StoreNotifier notifier) {
        this.notifier = notifier;
    }

    private boolean mayUpload(StoreAccess access, WaybillEntity w) {
        return access.isSelf(w.getRecipientUserId()) || access.isSelf(w.getIssuedBy())
                || (access.has(StorePermission.WAYBILL_UPLOAD) && access.canSeeBranch(w.getBranchId()));
    }

    /** A store officer who can issue from this store, or someone who may complete waybills by exception. */
    private boolean mayReview(StoreAccess access, WaybillEntity w) {
        if (!access.canSeeBranch(w.getBranchId())) return false;
        return (access.has(StorePermission.ISSUE) && access.canOperate(locations.store(w.getStoreId())))
                || access.has(StorePermission.WAYBILL_EXCEPTION);
    }

    /**
     * Uploads the copy of the waybill signed by both parties (PDF or image, checked by content). Once uploaded it cannot be
     * replaced: the store must reject it first, which keeps it on file. The waybill then waits for the store to check it.
     */
    @Transactional
    public WaybillDocument uploadSignedCopy(StoreAccess access, UUID id, byte[] content, String fileName) {
        WaybillEntity peek = visible(access, id);
        if (!mayUpload(access, peek)) {
            throw new ApiException(403, "Only the recipient, the issuer or someone allowed to upload signed waybills can do this");
        }
        WaybillEntity w = waybillRepository.lockById(id).orElseThrow(() -> new ApiException(404, "Waybill not found"));
        if (w.getStatus() == WaybillStatus.REVERSED) {
            throw new ApiException(409, "This waybill was reversed");
        }
        switch (w.getDocumentStatus()) {
            case SIGNED_COPY_UPLOADED -> throw new ApiException(409,
                    "A signed copy is already waiting to be checked. The store must reject it before another can be uploaded");
            case COMPLETED -> throw new ApiException(409, "This waybill is complete; its signed copy can no longer change");
            case NOT_REQUIRED -> throw new ApiException(409, "This waybill does not need a signed copy");
            default -> { }
        }
        StoreDocumentEntity doc = documents.attach(OwnerType.WAYBILL, w.getId(), StoreDocumentEntity.Kind.SIGNED_WAYBILL, content,
                fileName, access.userId());
        w.setDocumentStatus(WaybillDocumentStatus.SIGNED_COPY_UPLOADED);
        waybillRepository.saveAndFlush(w);
        history.record(RequisitionService.DOC, w.getRequisitionId(), "SIGNED_COPY_UPLOADED", access.userId(), w.getWaybillNo());
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("waybill", w.getWaybillNo());
        meta.put("file", doc.getFileName());
        meta.put("sha256", doc.getSha256());
        meta.put("before", WaybillDocumentStatus.AWAITING_SIGNED_COPY.name());
        meta.put("after", WaybillDocumentStatus.SIGNED_COPY_UPLOADED.name());
        audit.log(access.userId(), AuditAction.STORE_WAYBILL_COPY_UPLOADED, "StoreWaybill", w.getId(), meta);
        notifier.signedCopyUploaded(w, access.userId());
        return document(access, w);
    }

    /**
     * The store checks the uploaded copy. Accepted: the waybill is complete (and so is the requisition, once all its
     * waybills are). Rejected (with a reason): the copy stays on file as rejected and a new one can be uploaded.
     */
    @Transactional
    public WaybillDocument reviewSignedCopy(StoreAccess access, UUID id, ReviewRequest request) {
        WaybillEntity peek = visible(access, id);
        if (!mayReview(access, peek)) {
            throw new ApiException(403, "Only a store officer of this store can check signed copies");
        }
        RequisitionEntity r = requisitionRepository.lockById(peek.getRequisitionId()).orElseThrow();
        WaybillEntity w = waybillRepository.lockById(id).orElseThrow(() -> new ApiException(404, "Waybill not found"));
        if (request.version() != null && request.version() != w.getVersion()) {
            throw new ApiException(409, "This waybill changed since you opened it. Reload it and try again");
        }
        if (w.getDocumentStatus() != WaybillDocumentStatus.SIGNED_COPY_UPLOADED) {
            throw new ApiException(409, "There is no signed copy waiting to be checked on this waybill");
        }
        StoreDocumentEntity copy = documents.of(OwnerType.WAYBILL, w.getId()).stream()
                .filter(d -> d.getKind() == StoreDocumentEntity.Kind.SIGNED_WAYBILL && d.getStatus() == StoreDocumentEntity.Status.ACTIVE
                        && d.getReviewedAt() == null)
                .reduce((a, b) -> b)
                .orElseThrow(() -> new ApiException(409, "There is no signed copy waiting to be checked on this waybill"));
        if (access.isSelf(copy.getUploadedBy()) && access.role() != Role.ADMIN) {
            throw new ApiException(403, "You uploaded this copy: another store officer must check it");
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("waybill", w.getWaybillNo());
        meta.put("file", copy.getFileName());
        meta.put("before", WaybillDocumentStatus.SIGNED_COPY_UPLOADED.name());
        if (request.accept()) {
            documents.markReviewed(copy, access.userId(), Texts.trimToNull(request.note()));
            complete(w, access.userId(), null);
            history.record(RequisitionService.DOC, r.getId(), "SIGNED_COPY_ACCEPTED", access.userId(), w.getWaybillNo());
            meta.put("decision", "accepted");
        } else {
            String reason = Texts.required(request.note(), "A reason for rejecting the copy");
            documents.reject(copy, access.userId(), reason);
            w.setDocumentStatus(WaybillDocumentStatus.AWAITING_SIGNED_COPY);
            waybillRepository.saveAndFlush(w);
            history.record(RequisitionService.DOC, r.getId(), "SIGNED_COPY_REJECTED", access.userId(), w.getWaybillNo() + ": " + reason);
            meta.put("decision", "rejected");
            meta.put("reason", reason);
            notifier.signedCopyRejected(w, reason, access.userId());
        }
        meta.put("after", w.getDocumentStatus().name());
        audit.log(access.userId(), AuditAction.STORE_WAYBILL_COPY_REVIEWED, "StoreWaybill", w.getId(), meta);
        requisitions.refreshCompletion(access.userId(), r);
        return document(access, w);
    }

    /** Completes a waybill without an accepted signed copy, for a documented reason (store.waybill.exception). */
    @Transactional
    public WaybillDocument completeWithException(StoreAccess access, UUID id, ReviewRequest request) {
        access.require(StorePermission.WAYBILL_EXCEPTION);
        WaybillEntity peek = visible(access, id);
        access.assertBranch(peek.getBranchId());
        String reason = Texts.required(request.note(), "The reason for completing without a signed copy");
        RequisitionEntity r = requisitionRepository.lockById(peek.getRequisitionId()).orElseThrow();
        WaybillEntity w = waybillRepository.lockById(id).orElseThrow(() -> new ApiException(404, "Waybill not found"));
        if (w.getStatus() == WaybillStatus.REVERSED) {
            throw new ApiException(409, "This waybill was reversed");
        }
        WaybillDocumentStatus before = w.getDocumentStatus();
        if (before != WaybillDocumentStatus.AWAITING_SIGNED_COPY && before != WaybillDocumentStatus.SIGNED_COPY_UPLOADED) {
            throw new ApiException(409, before == WaybillDocumentStatus.COMPLETED ? "This waybill is already complete"
                    : "This waybill does not need a signed copy");
        }
        complete(w, access.userId(), reason);
        history.record(RequisitionService.DOC, r.getId(), "COMPLETED_BY_EXCEPTION", access.userId(), w.getWaybillNo() + ": " + reason);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("waybill", w.getWaybillNo());
        meta.put("exception", reason);
        meta.put("before", before.name());
        meta.put("after", WaybillDocumentStatus.COMPLETED.name());
        audit.log(access.userId(), AuditAction.STORE_WAYBILL_COMPLETED, "StoreWaybill", w.getId(), meta);
        requisitions.refreshCompletion(access.userId(), r);
        return document(access, w);
    }

    private void complete(WaybillEntity w, UUID actorId, String exception) {
        w.setDocumentStatus(WaybillDocumentStatus.COMPLETED);
        w.setCompletedBy(actorId);
        w.setCompletedAt(Instant.now());
        w.setCompletionException(exception);
        waybillRepository.saveAndFlush(w);
    }

    @Transactional(readOnly = true)
    public StoreDocumentService.Download signedCopy(StoreAccess access, UUID id, UUID documentId) {
        WaybillEntity w = visible(access, id);
        return documents.read(documents.owned(OwnerType.WAYBILL, w.getId(), documentId));
    }

    // ------------------------------------------------------------ acknowledgement

    /**
     * The recipient signs for the items. Either they are signed in themselves, or they enter their own PIN on the
     * storekeeper's terminal. Afterwards the waybill is locked: its content hash is stored and nothing on it changes.
     */
    @Transactional
    public WaybillDocument acknowledge(StoreAccess access, UUID id, AcknowledgeRequest request, String ip, String userAgent) {
        WaybillEntity peek = visible(access, id);
        kitchen.assertKitchenReceiver(peek, peek.getRecipientUserId(), peek.getRecipientName());
        boolean recipient = access.isSelf(peek.getRecipientUserId());
        AcknowledgementMethod method;
        if (recipient) {
            method = AcknowledgementMethod.OWN_SESSION;
        } else {
            access.require(StorePermission.ISSUE);
            access.assertOperate(locations.store(peek.getStoreId()));
            if (request.recipientPin() == null || request.recipientPin().isBlank()) {
                throw new ApiException(400, peek.getRecipientName() + " must enter their own PIN to sign on this device");
            }
            pinVerifier.verify(peek.getRecipientUserId(), request.recipientPin());
            method = AcknowledgementMethod.RECIPIENT_PIN;
        }
        byte[] png = SignatureImages.normalise(request.signature());

        WaybillEntity w = waybillRepository.lockById(id).orElseThrow(() -> new ApiException(404, "Waybill not found"));
        if (request.version() != null && request.version() != w.getVersion()) {
            throw new ApiException(409, "This waybill changed since you opened it. Reload it and try again");
        }
        if (w.getStatus() != WaybillStatus.PENDING_ACKNOWLEDGEMENT) {
            throw new ApiException(409, w.getStatus() == WaybillStatus.ACKNOWLEDGED
                    ? "This waybill has already been signed" : "This waybill was reversed and can no longer be signed");
        }
        Instant now = Instant.now();
        WaybillSignatureEntity signature = new WaybillSignatureEntity();
        signature.setWaybillId(w.getId());
        signature.setSignerUserId(w.getRecipientUserId());
        signature.setSignerName(w.getRecipientName());
        signature.setImagePng(png);
        signature.setImageSha256(SignatureImages.sha256(png));
        signature.setCapturedByUserId(access.userId());
        signature.setIpAddress(ip == null ? null : ip.substring(0, Math.min(ip.length(), 45)));
        signature.setUserAgent(userAgent == null ? null : userAgent.substring(0, Math.min(userAgent.length(), 300)));
        signature.setSignedAt(now);
        signatureRepository.save(signature);

        w.setStatus(WaybillStatus.ACKNOWLEDGED);
        w.setAcknowledgedAt(now);
        w.setAcknowledgementMethod(method);
        w.setContentHash(contentHash(w, signature.getImageSha256(), now));
        waybillRepository.saveAndFlush(w);
        // Consumables for kitchen ingredients reach kitchen stock only once the recipient has signed for them.
        kitchen.supplyFromWaybill(w, locations.store(w.getStoreId()), access.userId());

        history.record(RequisitionService.DOC, w.getRequisitionId(), "ACKNOWLEDGED", w.getRecipientUserId(),
                w.getWaybillNo() + (method == AcknowledgementMethod.RECIPIENT_PIN ? " (signed on store terminal with PIN)" : ""));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("waybill", w.getWaybillNo());
        meta.put("recipient", w.getRecipientName());
        meta.put("method", method.name());
        meta.put("contentHash", w.getContentHash());
        audit.log(access.userId(), AuditAction.STORE_WAYBILL_ACKNOWLEDGED, "StoreWaybill", w.getId(), meta);
        requisitionRepository.findById(w.getRequisitionId()).ifPresent(r -> requisitions.refreshCompletion(access.userId(), r));
        return document(access, w);
    }

    /** SHA-256 over the waybill's lasting content, so any later change to a signed waybill is detectable. */
    static String contentHash(WaybillEntity w, String signatureHash, Instant signedAt) {
        StringBuilder canonical = new StringBuilder()
                .append(w.getWaybillNo()).append('|').append(w.getRequisitionId()).append('|').append(w.getStoreId()).append('|')
                .append(w.getDepartmentId()).append('|').append(w.getIssuedBy()).append('|').append(w.getIssuedAt()).append('|')
                .append(w.getRecipientUserId()).append('|').append(w.getRecipientName()).append('|').append(signedAt).append('|')
                .append(signatureHash);
        for (WaybillItemEntity i : w.getItems()) {
            canonical.append('|').append(i.getLineNo()).append(':').append(i.getItemCode()).append(':')
                    .append(i.getQtyIssued().stripTrailingZeros().toPlainString()).append(':').append(i.getUnitCode()).append(':')
                    .append(i.getClassification()).append(':').append(i.getExpectedReturnDate());
        }
        return SignatureImages.sha256(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Transactional
    public byte[] signature(StoreAccess access, UUID id) {
        WaybillEntity w = visible(access, id);
        if (!canSeeSignature(access, w)) {
            throw new ApiException(403, "You are not allowed to see this signature");
        }
        WaybillSignatureEntity s = signatureRepository.findByWaybillId(w.getId())
                .orElseThrow(() -> new ApiException(404, "This waybill has not been signed"));
        if (!access.isSelf(w.getRecipientUserId())) {
            audit.log(access.userId(), AuditAction.STORE_SIGNATURE_VIEWED, "StoreWaybill", w.getId(), Map.of("waybill", w.getWaybillNo()));
        }
        return s.getImagePng();
    }

    byte[] signatureForDocument(WaybillEntity w) {
        return signatureRepository.findByWaybillId(w.getId()).map(WaybillSignatureEntity::getImagePng).orElse(null);
    }

    // ------------------------------------------------------------ printing

    /** Records a print or download: the copy number goes on the document. Never touches stock. */
    @Transactional
    public WaybillDocument recordPrint(StoreAccess access, UUID id, String kind) {
        visible(access, id);
        WaybillEntity w = waybillRepository.lockById(id).orElseThrow();
        w.setPrintCount(w.getPrintCount() + 1);
        w.setLastPrintedAt(Instant.now());
        waybillRepository.saveAndFlush(w);
        audit.log(access.userId(), AuditAction.STORE_WAYBILL_PRINTED, "StoreWaybill", w.getId(),
                Map.of("waybill", w.getWaybillNo(), "copy", w.getPrintCount(), "kind", kind));
        return document(access, w);
    }

    @Transactional
    public PdfFile pdf(StoreAccess access, UUID id) {
        WaybillDocument doc = recordPrint(access, id, "pdf");
        WaybillEntity w = waybillRepository.findById(id).orElseThrow();
        byte[] signature = doc.actions().viewSignature() || access.isSelf(w.getRecipientUserId()) ? signatureForDocument(w) : null;
        return new PdfFile(doc.number() + ".pdf", WaybillPdfWriter.write(doc, signature, requisitions.zone()));
    }

    public record PdfFile(String filename, byte[] content) {}

    // ------------------------------------------------------------ reversal

    /**
     * Undoes an issue that the recipient never signed (wrong items, wrong person): the stock goes back, the return
     * obligations are cancelled and the requisition lines reopen. The waybill stays on file marked REVERSED.
     */
    @Transactional
    public WaybillDocument reverse(StoreAccess access, UUID id, ReverseRequest request) {
        access.require(StorePermission.WAYBILL_REVERSE);
        String reason = Texts.required(request.reason(), "A reason for the reversal");
        WaybillEntity peek = visible(access, id);
        access.assertBranch(peek.getBranchId());
        RequisitionEntity r = requisitionRepository.lockById(peek.getRequisitionId()).orElseThrow();
        WaybillEntity w = waybillRepository.lockById(id).orElseThrow();
        if (w.getStatus() != WaybillStatus.PENDING_ACKNOWLEDGEMENT) {
            throw new ApiException(409, w.getStatus() == WaybillStatus.ACKNOWLEDGED
                    ? "A signed waybill cannot be reversed: record a return or a write-off instead"
                    : "This waybill has already been reversed");
        }
        if (w.getDocumentStatus() == WaybillDocumentStatus.SIGNED_COPY_UPLOADED || w.getDocumentStatus() == WaybillDocumentStatus.COMPLETED) {
            throw new ApiException(409, "A signed copy of this waybill is on file, so it cannot be reversed: record a return instead");
        }
        StoreEntity store = locations.store(w.getStoreId());
        Set<UUID> itemIds = new HashSet<>();
        w.getItems().forEach(i -> itemIds.add(i.getItemId()));
        Map<UUID, StoreBalanceEntity> balances = ledger.lock(store, itemIds, false);
        Map<UUID, RequisitionItemEntity> lines = r.getLines().stream().collect(Collectors.toMap(RequisitionItemEntity::getId, l -> l));
        Map<UUID, ReturnObligationEntity> obligations = obligationRepository.findByWaybillId(w.getId()).stream()
                .collect(Collectors.toMap(ReturnObligationEntity::getWaybillItemId, Function.identity()));
        StockLedgerService.Posting posting = new StockLedgerService.Posting(MovementType.ISSUE_REVERSAL, "WAYBILL", w.getId(),
                w.getWaybillNo(), w.getDepartmentId(), "Reversal: " + reason, access.userId());
        for (WaybillItemEntity i : w.getItems()) {
            StoreBalanceEntity balance = balances.get(i.getItemId());
            if (i.getClassification() == IssueClassification.RETURNABLE) {
                ledger.shift(store, balance, StockState.ON_LOAN, StockState.AVAILABLE, i.getQtyIssued(), i.getUnitCost(), posting);
                ReturnObligationEntity o = obligations.get(i.getId());
                if (o != null) {
                    o.setStatus(ObligationStatus.CANCELLED);
                    o.setQtyOutstanding(BigDecimal.ZERO.setScale(3));
                    obligationRepository.save(o);
                }
            } else {
                ledger.post(store, balance, StockState.AVAILABLE, i.getQtyIssued(), i.getUnitCost(), posting);
            }
            RequisitionItemEntity line = lines.get(i.getRequisitionItemId());
            line.setIssuedQty(line.getIssuedQty().subtract(i.getQtyIssued()));
        }
        r.setStatus(RequisitionService.statusAfterIssue(r));
        requisitionRepository.saveAndFlush(r);

        w.setStatus(WaybillStatus.REVERSED);
        w.setReversedBy(access.userId());
        w.setReversedAt(Instant.now());
        w.setReversalReason(reason);
        waybillRepository.saveAndFlush(w);

        history.record(RequisitionService.DOC, r.getId(), "WAYBILL_REVERSED", access.userId(), w.getWaybillNo() + ": " + reason);
        audit.log(access.userId(), AuditAction.STORE_WAYBILL_REVERSED, "StoreWaybill", w.getId(),
                Map.of("waybill", w.getWaybillNo(), "requisition", r.getRequisitionNo(), "reason", reason));
        return document(access, w);
    }

    // ------------------------------------------------------------ DTOs

    public record AcknowledgeRequest(@NotBlank String signature, @Size(max = 12) String recipientPin, Long version) {}

    public record ReverseRequest(@Size(max = 500) String reason) {}

    public record ReviewRequest(boolean accept, @Size(max = 500) String note, Long version) {}

    public record WaybillSummary(UUID id, String number, WaybillStatus status, UUID requisitionId, String requisitionNo,
                                 UUID storeId, String storeName, UUID departmentId, String departmentName, String issuedByName,
                                 Instant issuedAt, UUID recipientId, String recipientName, Instant acknowledgedAt, int lineCount,
                                 int returnableLines, BigDecimal outstandingQty, int printCount,
                                 WaybillDocumentStatus documentStatus) {}

    public record WaybillLine(int lineNo, UUID itemId, String itemCode, String itemName, String categoryName, String unitCode,
                              IssueClassification classification, BigDecimal qtyRequested, BigDecimal qtyApproved,
                              BigDecimal qtyIssued, LocalDate expectedReturnDate, BigDecimal qtyReturned,
                              BigDecimal qtyWrittenOff, BigDecimal qtyOutstanding, UUID obligationId,
                              ObligationStatus obligationStatus, BigDecimal unitCost) {}

    /**
     * {@code acknowledge}: the signed-in user is the recipient. {@code acknowledgeWithPin}: a storekeeper's terminal
     * may capture the recipient's signature after the recipient enters their own PIN.
     */
    public record Actions(boolean acknowledge, boolean acknowledgeWithPin, boolean reverse, boolean viewSignature,
                          boolean uploadSignedCopy, boolean reviewSignedCopy, boolean completeWithException) {}

    public record WaybillDocument(UUID id, String number, WaybillStatus status, String product, String venueName,
                                  UUID requisitionId, String requisitionNo, String purpose, UUID branchId, String branchName,
                                  UUID storeId, String storeCode, String storeName, UUID departmentId, String departmentName,
                                  UUID issuedById, String issuedByName, String issuedByStaffNo, Instant issuedAt,
                                  UUID recipientId, String recipientName, String recipientStaffNo,
                                  Instant acknowledgedAt, AcknowledgementMethod acknowledgementMethod, String contentHash,
                                  String signedByName, Instant signedAt,
                                  String reversedByName, Instant reversedAt, String reversalReason,
                                  int printCount, Instant lastPrintedAt, String notes, List<WaybillLine> lines,
                                  int returnableLines, int nonReturnableLines, BigDecimal valueIssued,
                                  String acknowledgementText, String returnableNote, String nonReturnableNote,
                                  List<SupplyLine> kitchenSupplies, Actions actions, long version,
                                  WaybillDocumentStatus documentStatus, String completedByName, Instant completedAt,
                                  String completionException, List<StoreDocumentService.DocumentView> signedCopies) {}
}
