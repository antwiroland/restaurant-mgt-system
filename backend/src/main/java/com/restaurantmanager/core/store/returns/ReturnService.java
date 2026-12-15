package com.restaurantmanager.core.store.returns;

import com.restaurantmanager.core.store.catalog.IssueClassification;
import com.restaurantmanager.core.store.waybill.WaybillDocumentStatus;
import com.restaurantmanager.core.store.waybill.WaybillItemRepository;
import com.restaurantmanager.core.store.waybill.WaybillItemEntity;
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
import com.restaurantmanager.core.store.common.Texts;
import com.restaurantmanager.core.store.ledger.MovementType;
import com.restaurantmanager.core.store.ledger.StockLedgerService;
import com.restaurantmanager.core.store.ledger.StockState;
import com.restaurantmanager.core.store.ledger.StoreBalanceEntity;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.location.StoreLocationService;
import com.restaurantmanager.core.store.requisition.RequisitionEntity;
import com.restaurantmanager.core.store.requisition.RequisitionRepository;
import com.restaurantmanager.core.store.requisition.RequisitionService;
import com.restaurantmanager.core.store.waybill.WaybillEntity;
import com.restaurantmanager.core.store.waybill.WaybillRepository;
import com.restaurantmanager.core.store.waybill.WaybillStatus;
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
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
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
 * Returnable stock out on loan, and its return to the store. A return clears the recipient's obligation by the
 * quantity brought back; GOOD items go back to available stock, anything else into quarantine for review.
 */
@Service
public class ReturnService {
    private final ReturnObligationRepository obligationRepository;
    private final StockReturnRepository returnRepository;
    private final StockReturnItemRepository returnItemRepository;
    private final WriteOffRepository writeOffRepository;
    private final WaybillRepository waybillRepository;
    private final RequisitionRepository requisitionRepository;
    private final StoreItemRepository itemRepository;
    private final StockLedgerService ledger;
    private final StoreLocationService locations;
    private final RequisitionService requisitions;
    private final DocumentNumberService numbers;
    private final ApprovalHistoryService history;
    private final UserRepository userRepository;
    private final StoreLookups lookups;
    private final StoreAuditService audit;
    private WaybillItemRepository waybillItemRepository;

    @org.springframework.beans.factory.annotation.Autowired
    void setWaybillItemRepository(WaybillItemRepository waybillItemRepository) {
        this.waybillItemRepository = waybillItemRepository;
    }

    public ReturnService(ReturnObligationRepository obligationRepository, StockReturnRepository returnRepository,
                         StockReturnItemRepository returnItemRepository, WriteOffRepository writeOffRepository,
                         WaybillRepository waybillRepository, RequisitionRepository requisitionRepository,
                         StoreItemRepository itemRepository, StockLedgerService ledger, StoreLocationService locations,
                         RequisitionService requisitions, DocumentNumberService numbers, ApprovalHistoryService history,
                         UserRepository userRepository, StoreLookups lookups, StoreAuditService audit) {
        this.obligationRepository = obligationRepository;
        this.returnRepository = returnRepository;
        this.returnItemRepository = returnItemRepository;
        this.writeOffRepository = writeOffRepository;
        this.waybillRepository = waybillRepository;
        this.requisitionRepository = requisitionRepository;
        this.itemRepository = itemRepository;
        this.ledger = ledger;
        this.locations = locations;
        this.requisitions = requisitions;
        this.numbers = numbers;
        this.history = history;
        this.userRepository = userRepository;
        this.lookups = lookups;
        this.audit = audit;
    }

    public java.time.ZoneId zone() {
        return requisitions.zone();
    }

    // ------------------------------------------------------------ visibility

    /** Store staff, approvers and auditors see their branches; department managers their department; everyone their own. */
    public boolean canView(StoreAccess access, ReturnObligationEntity o) {
        if (access.isSelf(o.getRecipientUserId())) return true;
        if (!access.canSeeBranch(o.getBranchId())) return false;
        if (access.has(StorePermission.REQUISITION_VIEW_ALL) || access.has(StorePermission.ISSUE)
                || access.has(StorePermission.RETURN_PROCESS) || access.has(StorePermission.AUDIT_VIEW)
                || access.has(StorePermission.WRITE_OFF_APPROVE) || access.has(StorePermission.REPORTS_VIEW)) {
            return true;
        }
        return (access.has(StorePermission.REQUISITION_ENDORSE) || access.has(StorePermission.WRITE_OFF_REQUEST))
                && Objects.equals(access.departmentId(), o.getDepartmentId());
    }

    // ------------------------------------------------------------ obligations

    public record ObligationFilter(String state, UUID branchId, UUID storeId, UUID departmentId, UUID recipientUserId,
                                   UUID waybillId, String q, LocalDate dueFrom, LocalDate dueTo, boolean mine) {}

    /** {@code state}: "open" (default), "overdue", "closed" or "all". */
    @Transactional(readOnly = true)
    public PageResult<ObligationView> obligations(StoreAccess access, ObligationFilter f, Integer page, Integer size) {
        return PageResult.of(allObligations(access, f), page, size);
    }

    @Transactional(readOnly = true)
    public List<ObligationView> allObligations(StoreAccess access, ObligationFilter f) {
        LocalDate today = requisitions.today();
        String state = f.state() == null || f.state().isBlank() ? "open" : f.state();
        List<ReturnObligationEntity> rows = obligationRepository.findAll().stream()
                .filter(o -> o.getStatus() != ObligationStatus.CANCELLED)
                .filter(o -> canView(access, o))
                .filter(o -> !f.mine() || access.isSelf(o.getRecipientUserId()))
                .filter(o -> switch (state) {
                    case "overdue" -> o.overdue(today);
                    case "closed" -> !o.open();
                    case "all" -> true;
                    default -> o.open();
                })
                .filter(o -> f.branchId() == null || f.branchId().equals(o.getBranchId()))
                .filter(o -> f.storeId() == null || f.storeId().equals(o.getStoreId()))
                .filter(o -> f.departmentId() == null || f.departmentId().equals(o.getDepartmentId()))
                .filter(o -> f.recipientUserId() == null || f.recipientUserId().equals(o.getRecipientUserId()))
                .filter(o -> f.waybillId() == null || f.waybillId().equals(o.getWaybillId()))
                .filter(o -> f.dueFrom() == null || !o.getExpectedReturnDate().isBefore(f.dueFrom()))
                .filter(o -> f.dueTo() == null || !o.getExpectedReturnDate().isAfter(f.dueTo()))
                .sorted(Comparator.comparing(ReturnObligationEntity::getExpectedReturnDate).thenComparing(ReturnObligationEntity::getCreatedAt))
                .toList();
        List<ObligationView> views = views(rows, today);
        String q = f.q() == null ? null : f.q().trim().toLowerCase();
        if (q == null || q.isEmpty()) return views;
        return views.stream().filter(v -> Texts.containsIgnoreCase(v.itemName(), q) || Texts.containsIgnoreCase(v.sku(), q)
                || Texts.containsIgnoreCase(v.waybillNo(), q) || Texts.containsIgnoreCase(v.recipientName(), q)).toList();
    }

    List<ObligationView> views(List<ReturnObligationEntity> rows, LocalDate today) {
        if (rows.isEmpty()) return List.of();
        Map<UUID, WaybillEntity> waybills = waybillRepository.findAllById(rows.stream().map(ReturnObligationEntity::getWaybillId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(WaybillEntity::getId, Function.identity()));
        Map<UUID, RequisitionEntity> reqs = requisitionRepository.findAllById(rows.stream().map(ReturnObligationEntity::getRequisitionId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(RequisitionEntity::getId, Function.identity()));
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(rows.stream().map(ReturnObligationEntity::getItemId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        Map<UUID, String> departments = lookups.departmentNames();
        Map<UUID, String> branches = lookups.branchNames();
        Map<UUID, String> names = lookups.userNames(rows.stream().map(ReturnObligationEntity::getRecipientUserId).toList());
        Map<UUID, String> stores = new HashMap<>();
        rows.forEach(o -> stores.computeIfAbsent(o.getStoreId(), id -> locations.store(id).getName()));
        Map<UUID, BigDecimal> pending = new HashMap<>();
        for (WriteOffEntity w : writeOffRepository.findByObligationIdIn(rows.stream().map(ReturnObligationEntity::getId).toList())) {
            if (w.getStatus() == WriteOffStatus.PENDING_APPROVAL) pending.merge(w.getObligationId(), w.getQuantity(), BigDecimal::add);
        }
        return rows.stream().map(o -> {
            StoreItemEntity item = items.get(o.getItemId());
            WaybillEntity w = waybills.get(o.getWaybillId());
            long overdueDays = o.overdue(today) ? ChronoUnit.DAYS.between(o.getExpectedReturnDate(), today) : 0;
            return new ObligationView(o.getId(), o.getStatus(), o.getWaybillId(), w == null ? null : w.getWaybillNo(),
                    w != null && w.getStatus() == WaybillStatus.ACKNOWLEDGED, o.getRequisitionId(),
                    reqs.containsKey(o.getRequisitionId()) ? reqs.get(o.getRequisitionId()).getRequisitionNo() : null,
                    o.getItemId(), item == null ? null : item.getSku(), item == null ? null : item.getName(),
                    item == null ? null : item.getBaseUnit().getCode(), item != null && item.getBaseUnit().isAllowsDecimal(),
                    o.getStoreId(), stores.get(o.getStoreId()), o.getBranchId(), branches.get(o.getBranchId()), o.getDepartmentId(),
                    departments.get(o.getDepartmentId()), o.getRecipientUserId(), names.get(o.getRecipientUserId()),
                    w == null ? null : w.getIssuedAt(), o.getQtyIssued(), o.getQtyReturned(), o.getQtyWrittenOff(),
                    o.getQtyOutstanding(), pending.getOrDefault(o.getId(), BigDecimal.ZERO), o.getExpectedReturnDate(),
                    o.getLastReturnedAt(), o.overdue(today), overdueDays,
                    item == null || item.getCostPrice() == null ? null : o.getQtyOutstanding().multiply(item.getCostPrice()));
        }).toList();
    }

    // ------------------------------------------------------------ recording a return

    /**
     * Records items brought back to one store. A line either clears a loan (returnable items, by {@code obligationId})
     * or brings back something issued for consumption (by {@code waybillItemId}, the line it was issued on). A line may not
     * exceed what is still outstanding on the loan, or what was issued on that waybill line less earlier returns. GOOD
     * items go back to available stock; anything else goes to quarantine for review. The same {@code requestKey} twice
     * records once.
     */
    @Transactional
    public ReturnView record(StoreAccess access, ReturnRequest request) {
        access.require(StorePermission.RETURN_PROCESS);
        String key = request.requestKey().trim();
        var earlier = returnRepository.findByRequestKey(key);
        if (earlier.isPresent()) {
            return view(earlier.get());
        }
        Set<UUID> ids = new HashSet<>();
        Set<UUID> consumableIds = new HashSet<>();
        for (ReturnLine line : request.lines()) {
            if ((line.obligationId() == null) == (line.waybillItemId() == null)) {
                throw new ApiException(400, "Each returned line must name either the loan it clears or the waybill line it was issued on");
            }
            boolean fresh = line.obligationId() != null ? ids.add(line.obligationId()) : consumableIds.add(line.waybillItemId());
            if (!fresh) {
                throw new ApiException(400, "Each item may appear once in a return; put the different conditions on separate returns");
            }
        }
        List<ReturnObligationEntity> obligations = ids.isEmpty() ? List.of() : obligationRepository.lockAll(ids);
        if (obligations.size() != ids.size()) {
            throw new ApiException(404, "Returnable item not found");
        }
        List<WaybillItemEntity> consumables = consumableIds.isEmpty() ? List.of() : waybillItemRepository.findAllById(consumableIds);
        if (consumables.size() != consumableIds.size()) {
            throw new ApiException(404, "Issued item not found");
        }
        var again = returnRepository.findByRequestKey(key);
        if (again.isPresent()) {
            return view(again.get());
        }
        Map<UUID, ReturnObligationEntity> byId = obligations.stream().collect(Collectors.toMap(ReturnObligationEntity::getId, Function.identity()));
        Map<UUID, WaybillItemEntity> consumableById = consumables.stream().collect(Collectors.toMap(WaybillItemEntity::getId, Function.identity()));
        Set<UUID> waybillIds = new HashSet<>();
        obligations.forEach(o -> waybillIds.add(o.getWaybillId()));
        consumables.forEach(i -> waybillIds.add(i.getWaybill().getId()));
        Map<UUID, WaybillEntity> waybills = waybillRepository.findAllById(waybillIds).stream()
                .collect(Collectors.toMap(WaybillEntity::getId, Function.identity()));
        Set<UUID> storeIds = waybills.values().stream().map(WaybillEntity::getStoreId).collect(Collectors.toSet());
        if (storeIds.size() != 1) {
            throw new ApiException(400, "Record returns to one store at a time");
        }
        StoreEntity store = locations.store(storeIds.iterator().next());
        access.assertOperate(store);
        if (!store.isActive()) {
            throw new ApiException(400, store.getName() + " is closed");
        }
        Set<UUID> itemIds = new HashSet<>();
        obligations.forEach(o -> itemIds.add(o.getItemId()));
        consumables.forEach(i -> itemIds.add(i.getItemId()));
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        Map<UUID, BigDecimal> returnedBefore = new HashMap<>();
        if (!consumableIds.isEmpty()) {
            returnItemRepository.findByWaybillItemIdIn(consumableIds)
                    .forEach(ri -> returnedBefore.merge(ri.getWaybillItemId(), ri.getQuantity(), BigDecimal::add));
        }

        Map<UUID, BigDecimal> quantities = new LinkedHashMap<>();
        for (ReturnLine line : request.lines()) {
            StoreItemEntity item;
            WaybillEntity w;
            BigDecimal limit;
            String limitText;
            if (line.obligationId() != null) {
                ReturnObligationEntity o = byId.get(line.obligationId());
                item = items.get(o.getItemId());
                w = waybills.get(o.getWaybillId());
                if (!o.open()) {
                    throw new ApiException(409, item.getName() + " on " + w.getWaybillNo() + " has nothing outstanding");
                }
                BigDecimal pending = writeOffRepository.pendingForObligation(o.getId());
                limit = o.getQtyOutstanding().subtract(pending);
                limitText = " is outstanding on " + w.getWaybillNo()
                        + (pending.signum() > 0 ? " (" + Quantities.plain(pending) + " is reported for write-off)" : "");
            } else {
                WaybillItemEntity wi = consumableById.get(line.waybillItemId());
                item = items.get(wi.getItemId());
                w = waybills.get(wi.getWaybill().getId());
                if (wi.getClassification() != IssueClassification.NON_RETURNABLE) {
                    throw new ApiException(400, item.getName() + " on " + w.getWaybillNo() + " is on loan: return it against its loan");
                }
                limit = wi.getQtyIssued().subtract(returnedBefore.getOrDefault(wi.getId(), BigDecimal.ZERO));
                limitText = " issued on " + w.getWaybillNo() + " has not already come back";
            }
            if (!received(w)) {
                throw new ApiException(409, "Waybill " + w.getWaybillNo()
                        + " has not been signed by the recipient yet: have it signed, or reverse it");
            }
            BigDecimal qty = Quantities.positive(line.quantity(), item.getBaseUnit(), "Returned quantity of " + item.getName());
            if (qty.compareTo(limit) > 0) {
                throw new ApiException(400, "Only " + Quantities.plain(limit.max(BigDecimal.ZERO)) + " " + item.getBaseUnit().getCode()
                        + " of " + item.getName() + limitText);
            }
            if (line.condition() != ItemCondition.GOOD && Texts.trimToNull(line.notes()) == null) {
                throw new ApiException(400, "Describe the condition of the " + item.getName() + " being returned "
                        + line.condition().name().toLowerCase());
            }
            quantities.put(line.obligationId() != null ? line.obligationId() : line.waybillItemId(), qty);
        }

        Set<UUID> recipients = waybills.values().stream().map(WaybillEntity::getRecipientUserId).collect(Collectors.toSet());
        UUID returnedBy = request.returnedByUserId() != null ? request.returnedByUserId()
                : recipients.size() == 1 ? recipients.iterator().next() : null;
        String returnedByName;
        if (returnedBy != null) {
            UserEntity user = userRepository.findById(returnedBy).orElseThrow(() -> new ApiException(404, "User not found"));
            returnedByName = user.getName();
        } else {
            returnedByName = Texts.required(request.returnedByName(), "The name of the person returning the items");
        }

        StockReturnEntity ret = new StockReturnEntity();
        ret.setReturnNo(numbers.next(DocumentType.RETURN));
        ret.setStoreId(store.getId());
        ret.setBranchId(store.getBranchId());
        Set<UUID> departments = waybills.values().stream().map(WaybillEntity::getDepartmentId).collect(Collectors.toSet());
        ret.setDepartmentId(departments.size() == 1 ? departments.iterator().next() : null);
        ret.setReturnedByUserId(returnedBy);
        ret.setReturnedByName(returnedByName);
        ret.setReceivedBy(access.userId());
        ret.setReceivedAt(Instant.now());
        ret.setNotes(Texts.trimToNull(request.notes()));
        ret.setRequestKey(key);
        for (ReturnLine line : request.lines()) {
            StockReturnItemEntity ri = new StockReturnItemEntity();
            if (line.obligationId() != null) {
                ReturnObligationEntity o = byId.get(line.obligationId());
                ri.setObligationId(o.getId());
                ri.setWaybillId(o.getWaybillId());
                ri.setItemId(o.getItemId());
                ri.setQuantity(quantities.get(o.getId()));
            } else {
                WaybillItemEntity wi = consumableById.get(line.waybillItemId());
                ri.setWaybillItemId(wi.getId());
                ri.setWaybillId(wi.getWaybill().getId());
                ri.setItemId(wi.getItemId());
                ri.setQuantity(quantities.get(wi.getId()));
            }
            ri.setCondition(line.condition());
            ri.setNotes(Texts.trimToNull(line.notes()));
            ret.addItem(ri);
        }
        returnRepository.saveAndFlush(ret);

        Map<UUID, StoreBalanceEntity> balances = ledger.lock(store, items.keySet(), true);
        Instant now = Instant.now();
        for (StockReturnItemEntity ri : ret.getItems()) {
            StoreItemEntity item = items.get(ri.getItemId());
            WaybillEntity w = waybills.get(ri.getWaybillId());
            StockState to = ri.getCondition().usable() ? StockState.AVAILABLE : StockState.QUARANTINE;
            String reason = "Returned " + ri.getCondition().name().toLowerCase() + " against " + w.getWaybillNo()
                    + (ri.getNotes() == null ? "" : ": " + ri.getNotes());
            if (ri.getObligationId() != null) {
                ReturnObligationEntity o = byId.get(ri.getObligationId());
                ledger.shift(store, balances.get(ri.getItemId()), StockState.ON_LOAN, to, ri.getQuantity(), item.getCostPrice(),
                        new StockLedgerService.Posting(MovementType.STOCK_RETURNED, "RETURN", ret.getId(), ret.getReturnNo(),
                                o.getDepartmentId(), reason, access.userId()));
                o.setQtyReturned(o.getQtyReturned().add(ri.getQuantity()));
                o.setLastReturnedAt(now);
                o.recompute();
                obligationRepository.save(o);
            } else {
                // Consumed stock coming back enters the store again, at the cost it left at.
                WaybillItemEntity wi = consumableById.get(ri.getWaybillItemId());
                BigDecimal cost = wi.getUnitCost() != null ? wi.getUnitCost() : item.getCostPrice();
                ledger.post(store, balances.get(ri.getItemId()), to, ri.getQuantity(), cost,
                        new StockLedgerService.Posting(MovementType.STOCK_RETURNED, "RETURN", ret.getId(), ret.getReturnNo(),
                                w.getDepartmentId(), reason, access.userId()));
            }
        }
        for (UUID requisitionId : waybills.values().stream().map(WaybillEntity::getRequisitionId).collect(Collectors.toSet())) {
            history.record(RequisitionService.DOC, requisitionId, "RETURN_RECORDED", access.userId(), ret.getReturnNo());
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("return", ret.getReturnNo());
        meta.put("store", store.getCode());
        meta.put("returnedBy", returnedByName);
        meta.put("lines", ret.getItems().stream().map(i -> Map.of("sku", items.get(i.getItemId()).getSku(),
                "waybill", waybills.get(i.getWaybillId()).getWaybillNo(),
                "quantity", i.getQuantity().toPlainString(), "condition", i.getCondition().name())).toList());
        audit.log(access.userId(), AuditAction.STORE_RETURN_RECORDED, "StoreReturn", ret.getId(), meta);
        return view(ret);
    }

    /**
     * The lines of a waybill issued for consumption, with how much of each could still come back. A store officer picks
     * from these to take back unused consumables against their original issue.
     */
    @Transactional(readOnly = true)
    public List<IssuedLine> issuedForConsumption(StoreAccess access, UUID waybillId) {
        access.require(StorePermission.RETURN_PROCESS);
        WaybillEntity w = waybillRepository.findById(waybillId).orElseThrow(() -> new ApiException(404, "Waybill not found"));
        access.assertOperate(locations.store(w.getStoreId()));
        List<WaybillItemEntity> lines = w.getItems().stream()
                .filter(i -> i.getClassification() == IssueClassification.NON_RETURNABLE).toList();
        Map<UUID, BigDecimal> returned = new HashMap<>();
        if (!lines.isEmpty()) {
            returnItemRepository.findByWaybillItemIdIn(lines.stream().map(WaybillItemEntity::getId).toList())
                    .forEach(ri -> returned.merge(ri.getWaybillItemId(), ri.getQuantity(), BigDecimal::add));
        }
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(lines.stream().map(WaybillItemEntity::getItemId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        boolean received = received(w);
        return lines.stream().map(i -> {
            StoreItemEntity item = items.get(i.getItemId());
            BigDecimal back = returned.getOrDefault(i.getId(), BigDecimal.ZERO);
            return new IssuedLine(i.getId(), w.getId(), w.getWaybillNo(), i.getItemId(), item == null ? null : item.getSku(),
                    item == null ? i.getItemName() : item.getName(), item == null ? null : item.getBaseUnit().getCode(),
                    item != null && item.getBaseUnit().isAllowsDecimal(), i.getQtyIssued(), back,
                    received ? i.getQtyIssued().subtract(back).max(BigDecimal.ZERO) : BigDecimal.ZERO, received);
        }).toList();
    }

    public record IssuedLine(UUID waybillItemId, UUID waybillId, String waybillNo, UUID itemId, String sku, String itemName,
                             String unitCode, boolean allowsDecimal, BigDecimal qtyIssued, BigDecimal qtyReturned,
                             BigDecimal qtyReturnable, boolean received) {}

    /** Received by the department: signed digitally by the recipient, or its signed paper copy accepted. */
    private static boolean received(WaybillEntity w) {
        return w.getStatus() == WaybillStatus.ACKNOWLEDGED
                || (w.getStatus() != WaybillStatus.REVERSED && w.getDocumentStatus() == WaybillDocumentStatus.COMPLETED);
    }

    // ------------------------------------------------------------ return history

    public record ReturnFilter(UUID branchId, UUID storeId, UUID departmentId, LocalDate from, LocalDate to, String q) {}

    @Transactional(readOnly = true)
    public PageResult<ReturnView> returns(StoreAccess access, ReturnFilter f, Integer page, Integer size) {
        return PageResult.of(allReturns(access, f), page, size);
    }

    @Transactional(readOnly = true)
    public List<ReturnView> allReturns(StoreAccess access, ReturnFilter f) {
        String q = f.q() == null ? null : f.q().trim().toLowerCase();
        boolean wide = access.has(StorePermission.RETURN_PROCESS) || access.has(StorePermission.ISSUE)
                || access.has(StorePermission.REQUISITION_VIEW_ALL) || access.has(StorePermission.AUDIT_VIEW)
                || access.has(StorePermission.REPORTS_VIEW);
        return returnRepository.findAllByOrderByReceivedAtDesc().stream()
                .filter(r -> (wide && access.canSeeBranch(r.getBranchId())) || access.isSelf(r.getReturnedByUserId())
                        || (access.has(StorePermission.REQUISITION_ENDORSE) && r.getDepartmentId() != null
                        && r.getDepartmentId().equals(access.departmentId())))
                .filter(r -> f.branchId() == null || f.branchId().equals(r.getBranchId()))
                .filter(r -> f.storeId() == null || f.storeId().equals(r.getStoreId()))
                .filter(r -> f.departmentId() == null || f.departmentId().equals(r.getDepartmentId()))
                .filter(r -> f.from() == null || !r.getReceivedAt().atZone(requisitions.zone()).toLocalDate().isBefore(f.from()))
                .filter(r -> f.to() == null || !r.getReceivedAt().atZone(requisitions.zone()).toLocalDate().isAfter(f.to()))
                .filter(r -> q == null || q.isEmpty() || r.getReturnNo().toLowerCase().contains(q) || Texts.containsIgnoreCase(r.getReturnedByName(), q))
                .map(this::view)
                .toList();
    }

    ReturnView view(StockReturnEntity r) {
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(r.getItems().stream().map(StockReturnItemEntity::getItemId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        Map<UUID, String> waybillNos = waybillRepository.findAllById(r.getItems().stream().map(StockReturnItemEntity::getWaybillId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(WaybillEntity::getId, WaybillEntity::getWaybillNo));
        Map<UUID, String> names = lookups.userNames(List.of(r.getReceivedBy()));
        List<ReturnLineView> lines = r.getItems().stream().map(i -> {
            StoreItemEntity item = items.get(i.getItemId());
            return new ReturnLineView(i.getObligationId(), i.getWaybillId(), waybillNos.get(i.getWaybillId()), i.getItemId(),
                    item == null ? null : item.getSku(), item == null ? null : item.getName(),
                    item == null ? null : item.getBaseUnit().getCode(), i.getQuantity(), i.getCondition(), i.getNotes());
        }).toList();
        return new ReturnView(r.getId(), r.getReturnNo(), r.getStoreId(), locations.store(r.getStoreId()).getName(), r.getBranchId(),
                r.getDepartmentId(), r.getDepartmentId() == null ? null : lookups.departmentNames().get(r.getDepartmentId()),
                r.getReturnedByUserId(), r.getReturnedByName(), r.getReceivedBy(), names.get(r.getReceivedBy()), r.getReceivedAt(),
                r.getNotes(), lines);
    }

    // ------------------------------------------------------------ DTOs

    /** Either {@code obligationId} (a returnable item on loan) or {@code waybillItemId} (an item issued for consumption). */
    public record ReturnLine(UUID obligationId, UUID waybillItemId, @NotNull BigDecimal quantity, @NotNull ItemCondition condition,
                             @Size(max = 500) String notes) {
        public ReturnLine(UUID obligationId, BigDecimal quantity, ItemCondition condition, String notes) {
            this(obligationId, null, quantity, condition, notes);
        }
    }

    public record ReturnRequest(@NotBlank @Size(max = 80) String requestKey, UUID returnedByUserId,
                                @Size(max = 160) String returnedByName, @NotEmpty List<@Valid ReturnLine> lines,
                                @Size(max = 1000) String notes) {}

    public record ObligationView(UUID id, ObligationStatus status, UUID waybillId, String waybillNo, boolean waybillSigned,
                                 UUID requisitionId, String requisitionNo, UUID itemId, String sku, String itemName,
                                 String unitCode, boolean decimalUnit, UUID storeId, String storeName, UUID branchId,
                                 String branchName, UUID departmentId, String departmentName, UUID recipientId,
                                 String recipientName, Instant issuedAt, BigDecimal qtyIssued, BigDecimal qtyReturned,
                                 BigDecimal qtyWrittenOff, BigDecimal qtyOutstanding, BigDecimal qtyPendingWriteOff,
                                 LocalDate expectedReturnDate, Instant lastReturnedAt, boolean overdue, long daysOverdue,
                                 BigDecimal outstandingValue) {}

    public record ReturnLineView(UUID obligationId, UUID waybillId, String waybillNo, UUID itemId, String sku, String itemName,
                                 String unitCode, BigDecimal quantity, ItemCondition condition, String notes) {}

    public record ReturnView(UUID id, String number, UUID storeId, String storeName, UUID branchId, UUID departmentId,
                             String departmentName, UUID returnedById, String returnedByName, UUID receivedById,
                             String receivedByName, Instant receivedAt, String notes, List<ReturnLineView> lines) {}
}
