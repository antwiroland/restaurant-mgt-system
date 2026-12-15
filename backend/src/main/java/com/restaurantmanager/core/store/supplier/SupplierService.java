package com.restaurantmanager.core.store.supplier;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.catalog.StoreItemRepository;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.store.common.StoreLookups;
import com.restaurantmanager.core.store.common.Texts;
import com.restaurantmanager.core.store.document.StoreDocumentEntity.OwnerType;
import com.restaurantmanager.core.store.document.StoreDocumentRepository;
import com.restaurantmanager.core.store.document.StoreDocumentService;
import com.restaurantmanager.core.store.document.StoreDocumentService.DocumentView;
import com.restaurantmanager.core.store.receiving.GoodsReceiptEntity;
import com.restaurantmanager.core.store.receiving.GoodsReceiptItemEntity;
import com.restaurantmanager.core.store.receiving.GoodsReceiptRepository;
import com.restaurantmanager.core.store.receiving.ReceiptStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Suppliers the store buys from. Registering and editing needs {@code store.supplier.manage}; seeing them needs
 * {@code store.supplier.view} or a receiving permission (receivers pick the supplier of each delivery). Suppliers are
 * shared by every branch; their delivery history is shown only for the branches the user can see. A supplier is never
 * deleted: deactivating stops new deliveries and keeps the history.
 */
@Service
public class SupplierService {
    private final SupplierRepository repository;
    private final GoodsReceiptRepository receipts;
    private final StoreItemRepository items;
    private final StoreDocumentRepository documentRepository;
    private final StoreDocumentService documents;
    private final StoreLookups lookups;
    private final StoreAuditService audit;

    public SupplierService(SupplierRepository repository, GoodsReceiptRepository receipts, StoreItemRepository items,
                           StoreDocumentRepository documentRepository, StoreDocumentService documents, StoreLookups lookups,
                           StoreAuditService audit) {
        this.repository = repository;
        this.receipts = receipts;
        this.items = items;
        this.documentRepository = documentRepository;
        this.documents = documents;
        this.lookups = lookups;
        this.audit = audit;
    }

    public SupplierEntity get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ApiException(404, "Supplier not found"));
    }

    /**
     * The supplier of a delivery being recorded: the chosen one, or the one with that name. A name not on file registers a
     * new supplier, which needs {@code store.supplier.manage}.
     */
    @Transactional
    public SupplierEntity resolveForDelivery(StoreAccess access, UUID supplierId, String name) {
        SupplierEntity supplier;
        if (supplierId != null) {
            supplier = get(supplierId);
        } else {
            String clean = Texts.required(name, "The supplier");
            var found = repository.findByNameIgnoreCase(clean);
            if (found.isPresent()) {
                supplier = found.get();
            } else {
                if (!access.has(StorePermission.SUPPLIER_MANAGE)) {
                    throw new ApiException(403, clean + " is not a registered supplier. Choose one from the list, or ask someone who manages suppliers to add it");
                }
                supplier = new SupplierEntity();
                supplier.setName(clean);
                supplier.setCreatedBy(access.userId());
                supplier.setUpdatedBy(access.userId());
                supplier = repository.saveAndFlush(supplier);
                audit.log(access.userId(), AuditAction.STORE_SUPPLIER_CHANGED, "StoreSupplier", supplier.getId(),
                        Map.of("change", "registered while receiving", "after", snapshot(supplier)));
            }
        }
        if (!supplier.isActive()) {
            throw new ApiException(400, supplier.getName() + " is deactivated and cannot deliver");
        }
        return supplier;
    }

    // ------------------------------------------------------------ register and edit

    @Transactional
    public SupplierView create(StoreAccess access, SupplierRequest request) {
        access.require(StorePermission.SUPPLIER_MANAGE);
        SupplierEntity s = new SupplierEntity();
        apply(s, request);
        s.setCreatedBy(access.userId());
        s.setUpdatedBy(access.userId());
        SupplierEntity saved = repository.saveAndFlush(s);
        audit.log(access.userId(), AuditAction.STORE_SUPPLIER_CHANGED, "StoreSupplier", saved.getId(),
                Map.of("change", "registered", "after", snapshot(saved)));
        return view(saved);
    }

    @Transactional
    public SupplierView update(StoreAccess access, UUID id, SupplierRequest request) {
        access.require(StorePermission.SUPPLIER_MANAGE);
        SupplierEntity s = get(id);
        checkVersion(s, request.version());
        Map<String, Object> before = snapshot(s);
        apply(s, request);
        s.setUpdatedBy(access.userId());
        SupplierEntity saved = repository.saveAndFlush(s);
        Map<String, Object> after = snapshot(saved);
        if (!before.equals(after)) {
            audit.log(access.userId(), AuditAction.STORE_SUPPLIER_CHANGED, "StoreSupplier", saved.getId(),
                    Map.of("change", "edited", "before", before, "after", after));
        }
        return view(saved);
    }

    @Transactional
    public SupplierView setActive(StoreAccess access, UUID id, boolean active, Long version, String reason) {
        access.require(StorePermission.SUPPLIER_MANAGE);
        SupplierEntity s = get(id);
        checkVersion(s, version);
        if (s.isActive() == active) {
            return view(s);
        }
        if (!active && receipts.findBySupplierIdOrderByReceivedAtDesc(id).stream().anyMatch(r -> r.getStatus() == ReceiptStatus.DRAFT)) {
            throw new ApiException(409, s.getName() + " has deliveries waiting to be confirmed: confirm or cancel them first");
        }
        s.setActive(active);
        s.setUpdatedBy(access.userId());
        SupplierEntity saved = repository.saveAndFlush(s);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("change", active ? "activated" : "deactivated");
        meta.put("supplier", s.getName());
        if (reason != null && !reason.isBlank()) meta.put("reason", reason.trim());
        audit.log(access.userId(), AuditAction.STORE_SUPPLIER_CHANGED, "StoreSupplier", saved.getId(), meta);
        return view(saved);
    }

    private void apply(SupplierEntity s, SupplierRequest r) {
        String name = Texts.required(r.name(), "The supplier name");
        repository.findByNameIgnoreCase(name).filter(other -> !other.getId().equals(s.getId())).ifPresent(other -> {
            throw new ApiException(409, "A supplier named " + other.getName() + " already exists");
        });
        s.setName(name);
        s.setContactPerson(Texts.trimToNull(r.contactPerson()));
        s.setPhone(Texts.trimToNull(r.phone()));
        s.setEmail(Texts.trimToNull(r.email()));
        s.setAddress(Texts.trimToNull(r.address()));
        s.setTaxId(Texts.trimToNull(r.taxId()));
        s.setNotes(Texts.trimToNull(r.notes()));
    }

    private static void checkVersion(SupplierEntity s, Long version) {
        if (version != null && version != s.getVersion()) {
            throw new ApiException(409, "Someone else changed this supplier. Reload it and try again");
        }
    }

    private static Map<String, Object> snapshot(SupplierEntity s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", s.getName());
        m.put("contactPerson", s.getContactPerson());
        m.put("phone", s.getPhone());
        m.put("email", s.getEmail());
        m.put("address", s.getAddress());
        m.put("taxId", s.getTaxId());
        m.put("notes", s.getNotes());
        m.put("active", s.isActive());
        return m;
    }

    // ------------------------------------------------------------ reading

    public static void requireView(StoreAccess access) {
        if (!access.has(StorePermission.SUPPLIER_VIEW) && !access.has(StorePermission.SUPPLIER_MANAGE)
                && !access.has(StorePermission.STOCK_RECEIVE) && !access.has(StorePermission.RECEIPT_CREATE)
                && !access.has(StorePermission.REPORTS_VIEW)) {
            throw new ApiException(403, "You do not have access to suppliers");
        }
    }

    @Transactional(readOnly = true)
    public PageResult<SupplierView> list(StoreAccess access, String q, Boolean active, Integer page, Integer size) {
        requireView(access);
        String needle = q == null ? "" : q.trim().toLowerCase();
        List<SupplierView> rows = repository.findAllByOrderByNameAsc().stream()
                .filter(s -> active == null || s.isActive() == active)
                .filter(s -> needle.isEmpty() || s.getName().toLowerCase().contains(needle)
                        || Texts.containsIgnoreCase(s.getContactPerson(), needle) || Texts.containsIgnoreCase(s.getPhone(), needle)
                        || Texts.containsIgnoreCase(s.getEmail(), needle) || Texts.containsIgnoreCase(s.getTaxId(), needle))
                .map(this::view)
                .toList();
        return PageResult.of(rows, page, size);
    }

    @Transactional(readOnly = true)
    public SupplierDetail detail(StoreAccess access, UUID id) {
        requireView(access);
        SupplierEntity s = get(id);
        List<GoodsReceiptEntity> deliveries = receipts.findBySupplierIdOrderByReceivedAtDesc(id).stream()
                .filter(r -> access.canSeeBranch(r.getBranchId()))
                .toList();
        List<GoodsReceiptEntity> confirmed = deliveries.stream().filter(r -> r.getStatus() == ReceiptStatus.CONFIRMED).toList();

        // Items supplied: totals over confirmed deliveries, with the last price paid.
        Map<UUID, ItemTotals> byItem = new LinkedHashMap<>();
        for (GoodsReceiptEntity r : confirmed) {
            for (GoodsReceiptItemEntity line : r.getItems()) {
                ItemTotals t = byItem.computeIfAbsent(line.getItemId(), k -> new ItemTotals());
                t.accepted = t.accepted.add(line.getQuantityBase());
                t.damagedOrRejected = t.damagedOrRejected.add(line.getQuantityDamaged()).add(line.getQuantityRejected());
                t.value = t.value.add(line.getLineValue());
                t.deliveries++;
                if (t.lastDate == null) {
                    t.lastDate = r.getReceivedOn();
                    t.lastUnitCostBase = line.getUnitCostBase();
                }
            }
        }
        Map<UUID, StoreItemEntity> itemsById = items.findAllById(byItem.keySet()).stream()
                .collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        List<SuppliedItem> supplied = byItem.entrySet().stream().map(e -> {
            StoreItemEntity item = itemsById.get(e.getKey());
            ItemTotals t = e.getValue();
            return new SuppliedItem(e.getKey(), item == null ? null : item.getSku(), item == null ? null : item.getName(),
                    item == null ? null : item.getBaseUnit().getCode(), t.accepted, t.damagedOrRejected, t.value, t.deliveries,
                    t.lastDate, t.lastUnitCostBase);
        }).sorted(Comparator.comparing(SuppliedItem::value).reversed()).toList();

        Map<UUID, List<DocumentView>> docs = new HashMap<>();
        if (!deliveries.isEmpty()) {
            var rows = documentRepository.findByOwnerTypeAndOwnerIdIn(OwnerType.GOODS_RECEIPT, deliveries.stream().map(GoodsReceiptEntity::getId).toList());
            rows.stream().collect(Collectors.groupingBy(d -> d.getOwnerId()))
                    .forEach((owner, list) -> docs.put(owner, documents.views(list)));
        }
        Map<UUID, String> branches = lookups.branchNames();
        Map<UUID, String> names = lookups.userNames(deliveries.stream().map(GoodsReceiptEntity::getReceivedBy).filter(Objects::nonNull).distinct().toList());
        List<Delivery> history = deliveries.stream().map(r -> new Delivery(r.getId(), r.getReceiptNo(), r.getStatus().name(),
                r.getInvoiceNo(), r.getDeliveryNoteNo(), r.getReceivedOn(), r.getReceivedAt(), r.getConfirmedAt(),
                r.getBranchId() == null ? null : branches.get(r.getBranchId()), names.get(r.getReceivedBy()), r.getTotalValue(),
                r.getItems().stream().anyMatch(i -> i.getQuantityDamaged().signum() > 0 || i.getQuantityRejected().signum() > 0
                        || (i.getQuantityOrdered() != null && i.getQuantityReceived() != null && i.getQuantityOrdered().compareTo(i.getQuantityReceived()) > 0)),
                docs.getOrDefault(r.getId(), List.of()))).toList();

        BigDecimal totalValue = confirmed.stream().map(GoodsReceiptEntity::getTotalValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        LocalDate last = confirmed.stream().map(GoodsReceiptEntity::getReceivedOn).filter(Objects::nonNull).max(LocalDate::compareTo).orElse(null);
        return new SupplierDetail(view(s), confirmed.size(), totalValue, last, supplied, history);
    }

    private SupplierView view(SupplierEntity s) {
        return new SupplierView(s.getId(), s.getName(), s.getContactPerson(), s.getPhone(), s.getEmail(), s.getAddress(), s.getTaxId(),
                s.getNotes(), s.isActive(), s.getCreatedAt(), s.getUpdatedAt(), s.getVersion());
    }

    private static final class ItemTotals {
        BigDecimal accepted = BigDecimal.ZERO;
        BigDecimal damagedOrRejected = BigDecimal.ZERO;
        BigDecimal value = BigDecimal.ZERO;
        int deliveries;
        LocalDate lastDate;
        BigDecimal lastUnitCostBase;
    }

    public record SupplierRequest(@NotBlank @Size(max = 160) String name, @Size(max = 160) String contactPerson,
                                  @Size(max = 30) String phone, @Email @Size(max = 160) String email, @Size(max = 500) String address,
                                  @Size(max = 60) String taxId, @Size(max = 1000) String notes, Long version) {}

    public record StatusRequest(Long version, @Size(max = 500) String reason) {}

    public record SupplierView(UUID id, String name, String contactPerson, String phone, String email, String address, String taxId,
                               String notes, boolean active, Instant createdAt, Instant updatedAt, long version) {}

    public record SuppliedItem(UUID itemId, String sku, String name, String baseUnitCode, BigDecimal quantityAccepted,
                               BigDecimal quantityDamagedOrRejected, BigDecimal value, int deliveries, LocalDate lastDelivered,
                               BigDecimal lastUnitCost) {}

    public record Delivery(UUID receiptId, String number, String status, String invoiceNo, String deliveryNoteNo, LocalDate receivedOn,
                           Instant recordedAt, Instant confirmedAt, String branchName, String receivedByName, BigDecimal totalValue,
                           boolean discrepancies, List<DocumentView> documents) {}

    public record SupplierDetail(SupplierView supplier, int deliveries, BigDecimal totalValue, LocalDate lastDelivery,
                                 List<SuppliedItem> items, List<Delivery> history) {}
}
