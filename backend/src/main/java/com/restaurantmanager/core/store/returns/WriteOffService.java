package com.restaurantmanager.core.store.returns;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.catalog.StoreItemRepository;
import com.restaurantmanager.core.store.common.ApprovalHistoryService;
import com.restaurantmanager.core.store.common.DocumentNumberService;
import com.restaurantmanager.core.store.common.DocumentType;
import com.restaurantmanager.core.store.common.PageResult;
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
import com.restaurantmanager.core.store.requisition.RequisitionService;
import com.restaurantmanager.core.store.waybill.WaybillEntity;
import com.restaurantmanager.core.store.waybill.WaybillRepository;
import com.restaurantmanager.core.store.waybill.WaybillStatus;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
 * Missing, lost and damaged items: someone reports them (with a reason and who is responsible), and a second,
 * authorised person approves before anything leaves the books. Outstanding returnables are never cleared any other way.
 */
@Service
public class WriteOffService {
    private final WriteOffRepository repository;
    private final ReturnObligationRepository obligationRepository;
    private final WaybillRepository waybillRepository;
    private final StoreItemRepository itemRepository;
    private final StockLedgerService ledger;
    private final StoreLocationService locations;
    private final ReturnService returns;
    private final DocumentNumberService numbers;
    private final StoreSettingsService settings;
    private final ApprovalHistoryService history;
    private final UserRepository userRepository;
    private final StoreLookups lookups;
    private final StoreAuditService audit;
    private final com.restaurantmanager.core.hr.org.DepartmentRepository departmentRepository;

    private com.restaurantmanager.core.store.common.StoreNotifier notifier;

    @org.springframework.beans.factory.annotation.Autowired
    void setNotifier(com.restaurantmanager.core.store.common.StoreNotifier notifier) {
        this.notifier = notifier;
    }

    public WriteOffService(WriteOffRepository repository, ReturnObligationRepository obligationRepository,
                           WaybillRepository waybillRepository, StoreItemRepository itemRepository, StockLedgerService ledger,
                           StoreLocationService locations, ReturnService returns, DocumentNumberService numbers,
                           StoreSettingsService settings, ApprovalHistoryService history, UserRepository userRepository,
                           StoreLookups lookups, StoreAuditService audit,
                           com.restaurantmanager.core.hr.org.DepartmentRepository departmentRepository) {
        this.repository = repository;
        this.obligationRepository = obligationRepository;
        this.waybillRepository = waybillRepository;
        this.itemRepository = itemRepository;
        this.ledger = ledger;
        this.locations = locations;
        this.returns = returns;
        this.numbers = numbers;
        this.settings = settings;
        this.history = history;
        this.userRepository = userRepository;
        this.lookups = lookups;
        this.audit = audit;
        this.departmentRepository = departmentRepository;
    }

    @Transactional
    public WriteOffView request(StoreAccess access, WriteOffRequest request) {
        access.require(StorePermission.WRITE_OFF_REQUEST);
        String reason = Texts.required(request.reason(), "A reason");
        WriteOffEntity w = new WriteOffEntity();
        w.setSource(request.source());
        w.setKind(request.kind());
        w.setReason(reason);
        w.setComments(Texts.trimToNull(request.comments()));
        StoreItemEntity item;
        if (request.source() == WriteOffSource.OBLIGATION) {
            if (request.obligationId() == null) {
                throw new ApiException(400, "Choose the returnable item being written off");
            }
            ReturnObligationEntity o = obligationRepository.lockAll(List.of(request.obligationId())).stream().findFirst()
                    .orElseThrow(() -> new ApiException(404, "Returnable item not found"));
            if (!returns.canView(access, o)) {
                throw new ApiException(404, "Returnable item not found");
            }
            if (!o.open()) {
                throw new ApiException(409, "Nothing is outstanding on this item");
            }
            WaybillEntity waybill = waybillRepository.findById(o.getWaybillId()).orElseThrow();
            if (waybill.getStatus() != WaybillStatus.ACKNOWLEDGED) {
                throw new ApiException(409, "Waybill " + waybill.getWaybillNo() + " was never signed: reverse it instead of writing items off");
            }
            item = itemRepository.findById(o.getItemId()).orElseThrow();
            BigDecimal qty = Quantities.positive(request.quantity(), item.getBaseUnit(), "Quantity");
            BigDecimal free = o.getQtyOutstanding().subtract(repository.pendingForObligation(o.getId()));
            if (qty.compareTo(free) > 0) {
                throw new ApiException(400, "Only " + Quantities.plain(free) + " " + item.getBaseUnit().getCode()
                        + " of " + item.getName() + " is outstanding and not already reported");
            }
            w.setObligationId(o.getId());
            w.setStoreId(o.getStoreId());
            w.setBranchId(o.getBranchId());
            w.setQuantity(qty);
            w.setResponsibleDepartmentId(request.responsibleDepartmentId() != null ? request.responsibleDepartmentId() : o.getDepartmentId());
            w.setResponsibleUserId(request.responsibleUserId() != null ? request.responsibleUserId() : o.getRecipientUserId());
        } else {
            if (request.storeId() == null || request.itemId() == null) {
                throw new ApiException(400, "Choose the store and the quarantined item");
            }
            StoreEntity store = locations.visibleStore(access, request.storeId());
            access.assertOperate(store);
            item = itemRepository.findById(request.itemId()).orElseThrow(() -> new ApiException(404, "Item not found"));
            BigDecimal qty = Quantities.positive(request.quantity(), item.getBaseUnit(), "Quantity");
            Map<UUID, StoreBalanceEntity> locked = ledger.lock(store, List.of(item.getId()), false);
            StoreBalanceEntity balance = locked.get(item.getId());
            BigDecimal free = (balance == null ? BigDecimal.ZERO : balance.getQuarantine())
                    .subtract(repository.pendingForQuarantine(store.getId(), item.getId()));
            if (qty.compareTo(free) > 0) {
                throw new ApiException(400, "Only " + Quantities.plain(free) + " " + item.getBaseUnit().getCode() + " of " + item.getName()
                        + " is in quarantine and not already reported");
            }
            if (request.responsibleDepartmentId() == null && request.responsibleUserId() == null) {
                throw new ApiException(400, "Name the department or person responsible");
            }
            w.setStoreId(store.getId());
            w.setBranchId(store.getBranchId());
            w.setQuantity(qty);
            w.setResponsibleDepartmentId(request.responsibleDepartmentId());
            w.setResponsibleUserId(request.responsibleUserId());
        }
        if (w.getResponsibleDepartmentId() != null && !departmentRepository.existsById(w.getResponsibleDepartmentId())) {
            throw new ApiException(404, "Department not found");
        }
        if (w.getResponsibleUserId() != null && !userRepository.existsById(w.getResponsibleUserId())) {
            throw new ApiException(404, "User not found");
        }
        w.setItemId(item.getId());
        w.setUnitCost(item.getCostPrice());
        w.setRequestedBy(access.userId());
        w.setRequestedAt(Instant.now());
        w.setWriteOffNo(numbers.next(DocumentType.WRITE_OFF));
        repository.saveAndFlush(w);
        history.record("WRITE_OFF", w.getId(), "REQUESTED", access.userId(), reason);
        audit.log(access.userId(), AuditAction.STORE_WRITE_OFF_REQUESTED, "StoreWriteOff", w.getId(), meta(w, item));
        notifier.writeOffRequested(w, item.getName(), access.userId());
        return views(List.of(w)).get(0);
    }

    @Transactional
    public WriteOffView approve(StoreAccess access, UUID id, DecisionRequest request) {
        access.require(StorePermission.WRITE_OFF_APPROVE);
        WriteOffEntity w = pending(access, id, request.version());
        StoreItemEntity item = itemRepository.findById(w.getItemId()).orElseThrow();
        StoreEntity store = locations.store(w.getStoreId());
        Map<UUID, StoreBalanceEntity> locked = ledger.lock(store, List.of(item.getId()), false);
        StockLedgerService.Posting posting = new StockLedgerService.Posting(MovementType.WRITE_OFF, "WRITE_OFF", w.getId(),
                w.getWriteOffNo(), w.getResponsibleDepartmentId(), w.getKind().name().toLowerCase() + ": " + w.getReason(), access.userId());
        if (w.getSource() == WriteOffSource.OBLIGATION) {
            ReturnObligationEntity o = obligationRepository.lockAll(List.of(w.getObligationId())).get(0);
            if (w.getQuantity().compareTo(o.getQtyOutstanding()) > 0) {
                throw new ApiException(409, "Only " + Quantities.plain(o.getQtyOutstanding()) + " is still outstanding: reject this write-off and report again");
            }
            ledger.post(store, locked.get(item.getId()), StockState.ON_LOAN, w.getQuantity().negate(), w.getUnitCost(), posting);
            o.setQtyWrittenOff(o.getQtyWrittenOff().add(w.getQuantity()));
            o.recompute();
            obligationRepository.save(o);
            history.record(RequisitionService.DOC, o.getRequisitionId(), "WRITE_OFF_APPROVED", access.userId(), w.getWriteOffNo());
        } else {
            ledger.post(store, locked.get(item.getId()), StockState.QUARANTINE, w.getQuantity().negate(), w.getUnitCost(), posting);
        }
        w.setStatus(WriteOffStatus.APPROVED);
        w.setDecidedBy(access.userId());
        w.setDecidedAt(Instant.now());
        w.setDecisionComment(Texts.trimToNull(request.comment()));
        repository.saveAndFlush(w);
        history.record("WRITE_OFF", w.getId(), "APPROVED", access.userId(), request.comment());
        Map<String, Object> meta = meta(w, item);
        meta.put("decision", "approved");
        audit.log(access.userId(), AuditAction.STORE_WRITE_OFF_DECIDED, "StoreWriteOff", w.getId(), meta);
        return views(List.of(w)).get(0);
    }

    @Transactional
    public WriteOffView reject(StoreAccess access, UUID id, DecisionRequest request) {
        access.require(StorePermission.WRITE_OFF_APPROVE);
        String reason = Texts.required(request.comment(), "A reason for rejecting");
        WriteOffEntity w = pending(access, id, request.version());
        w.setStatus(WriteOffStatus.REJECTED);
        w.setDecidedBy(access.userId());
        w.setDecidedAt(Instant.now());
        w.setDecisionComment(reason);
        repository.saveAndFlush(w);
        history.record("WRITE_OFF", w.getId(), "REJECTED", access.userId(), reason);
        Map<String, Object> meta = meta(w, itemRepository.findById(w.getItemId()).orElseThrow());
        meta.put("decision", "rejected");
        meta.put("comment", reason);
        audit.log(access.userId(), AuditAction.STORE_WRITE_OFF_DECIDED, "StoreWriteOff", w.getId(), meta);
        return views(List.of(w)).get(0);
    }

    private WriteOffEntity pending(StoreAccess access, UUID id, Long version) {
        WriteOffEntity w = repository.findById(id).orElseThrow(() -> new ApiException(404, "Write-off not found"));
        if (!access.canSeeBranch(w.getBranchId())) {
            throw new ApiException(404, "Write-off not found");
        }
        if (version != null && version != w.getVersion()) {
            throw new ApiException(409, "This write-off changed since you opened it. Reload it and try again");
        }
        if (w.getStatus() != WriteOffStatus.PENDING_APPROVAL) {
            throw new ApiException(409, "This write-off has already been decided");
        }
        if (!settings.current().isAllowSelfApproval() && access.isSelf(w.getRequestedBy())) {
            throw new ApiException(403, "You cannot decide a write-off you reported: another authorised person must do it");
        }
        return w;
    }

    private Map<String, Object> meta(WriteOffEntity w, StoreItemEntity item) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("number", w.getWriteOffNo());
        meta.put("source", w.getSource().name());
        meta.put("kind", w.getKind().name());
        meta.put("sku", item.getSku());
        meta.put("quantity", w.getQuantity().toPlainString());
        meta.put("reason", w.getReason());
        return meta;
    }

    // ------------------------------------------------------------ queries

    public record WriteOffFilter(WriteOffStatus status, UUID branchId, UUID storeId, LocalDate from, LocalDate to) {}

    @Transactional(readOnly = true)
    public PageResult<WriteOffView> list(StoreAccess access, WriteOffFilter f, Integer page, Integer size) {
        return PageResult.of(all(access, f), page, size);
    }

    @Transactional(readOnly = true)
    public List<WriteOffView> all(StoreAccess access, WriteOffFilter f) {
        boolean wide = access.has(StorePermission.WRITE_OFF_APPROVE) || access.has(StorePermission.AUDIT_VIEW)
                || access.has(StorePermission.REPORTS_VIEW) || access.has(StorePermission.RETURN_PROCESS);
        List<WriteOffEntity> rows = repository.findAllByOrderByRequestedAtDesc().stream()
                .filter(w -> access.isSelf(w.getRequestedBy()) || (wide && access.canSeeBranch(w.getBranchId()))
                        || (Objects.equals(access.departmentId(), w.getResponsibleDepartmentId()) && access.has(StorePermission.WRITE_OFF_REQUEST)))
                .filter(w -> f.status() == null || w.getStatus() == f.status())
                .filter(w -> f.branchId() == null || f.branchId().equals(w.getBranchId()))
                .filter(w -> f.storeId() == null || f.storeId().equals(w.getStoreId()))
                .filter(w -> f.from() == null || !w.getRequestedAt().atZone(returns.zone()).toLocalDate().isBefore(f.from()))
                .filter(w -> f.to() == null || !w.getRequestedAt().atZone(returns.zone()).toLocalDate().isAfter(f.to()))
                .toList();
        return views(rows);
    }

    List<WriteOffView> views(List<WriteOffEntity> rows) {
        if (rows.isEmpty()) return List.of();
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(rows.stream().map(WriteOffEntity::getItemId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        Set<UUID> people = new HashSet<>();
        rows.forEach(w -> {
            people.add(w.getRequestedBy());
            people.add(w.getDecidedBy());
            people.add(w.getResponsibleUserId());
        });
        Map<UUID, String> names = lookups.userNames(people);
        Map<UUID, String> departments = lookups.departmentNames();
        Map<UUID, String> stores = new java.util.HashMap<>();
        rows.forEach(w -> stores.computeIfAbsent(w.getStoreId(), sid -> locations.store(sid).getName()));
        Map<UUID, String> waybillNos = new java.util.HashMap<>();
        for (WriteOffEntity w : rows) {
            if (w.getObligationId() != null) {
                obligationRepository.findById(w.getObligationId()).flatMap(o -> waybillRepository.findById(o.getWaybillId()))
                        .ifPresent(wb -> waybillNos.put(w.getId(), wb.getWaybillNo()));
            }
        }
        return rows.stream().map(w -> {
            StoreItemEntity item = items.get(w.getItemId());
            return new WriteOffView(w.getId(), w.getWriteOffNo(), w.getStatus(), w.getSource(), w.getKind(), w.getObligationId(),
                    waybillNos.get(w.getId()), w.getStoreId(), stores.get(w.getStoreId()), w.getItemId(), item.getSku(), item.getName(),
                    item.getBaseUnit().getCode(), w.getQuantity(), w.getUnitCost(),
                    w.getUnitCost() == null ? null : w.getQuantity().multiply(w.getUnitCost()).setScale(2, RoundingMode.HALF_UP),
                    w.getReason(), w.getComments(), w.getResponsibleDepartmentId(), departments.get(w.getResponsibleDepartmentId()),
                    w.getResponsibleUserId(), names.get(w.getResponsibleUserId()), w.getRequestedBy(), names.get(w.getRequestedBy()),
                    w.getRequestedAt(), w.getDecidedBy(), names.get(w.getDecidedBy()), w.getDecidedAt(), w.getDecisionComment(),
                    w.getVersion());
        }).toList();
    }

    // ------------------------------------------------------------ DTOs

    public record WriteOffRequest(@NotNull WriteOffSource source, UUID obligationId, UUID storeId, UUID itemId,
                                  @NotNull BigDecimal quantity, @NotNull WriteOffKind kind, @Size(max = 500) String reason,
                                  @Size(max = 1000) String comments, UUID responsibleDepartmentId, UUID responsibleUserId) {}

    public record DecisionRequest(@Size(max = 500) String comment, Long version) {}

    public record WriteOffView(UUID id, String number, WriteOffStatus status, WriteOffSource source, WriteOffKind kind,
                               UUID obligationId, String waybillNo, UUID storeId, String storeName, UUID itemId, String sku,
                               String itemName, String unitCode, BigDecimal quantity, BigDecimal unitCost, BigDecimal value,
                               String reason, String comments, UUID responsibleDepartmentId, String responsibleDepartmentName,
                               UUID responsibleUserId, String responsibleUserName, UUID requestedById, String requestedByName,
                               Instant requestedAt, UUID decidedById, String decidedByName, Instant decidedAt,
                               String decisionComment, long version) {}
}
