package com.restaurantmanager.core.store.receiving;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.reporting.PdfTableDocument;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.CatalogService;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.catalog.StoreItemRepository;
import com.restaurantmanager.core.store.catalog.StoreUnitEntity;
import com.restaurantmanager.core.store.catalog.StoreUnitRepository;
import com.restaurantmanager.core.store.common.DocumentNumberService;
import com.restaurantmanager.core.store.common.DocumentType;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.common.Quantities;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.store.common.StoreLookups;
import com.restaurantmanager.core.store.common.Texts;
import com.restaurantmanager.core.store.document.StoreDocumentEntity;
import com.restaurantmanager.core.store.document.StoreDocumentEntity.Kind;
import com.restaurantmanager.core.store.document.StoreDocumentEntity.OwnerType;
import com.restaurantmanager.core.store.document.StoreDocumentService;
import com.restaurantmanager.core.store.document.StoreDocumentService.DocumentView;
import com.restaurantmanager.core.store.ledger.MovementType;
import com.restaurantmanager.core.store.ledger.StockLedgerService;
import com.restaurantmanager.core.store.ledger.StockState;
import com.restaurantmanager.core.store.ledger.StoreBalanceEntity;
import com.restaurantmanager.core.store.ledger.StoreBalanceRepository;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.location.StoreLocationService;
import com.restaurantmanager.core.store.supplier.SupplierEntity;
import com.restaurantmanager.core.store.supplier.SupplierService;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Goods received notes: the only way purchased stock enters a store (after its opening balance).
 *
 * <p>A delivery is recorded (a DRAFT, which moves no stock) and then confirmed by someone holding
 * {@code store.stock.receive}; only confirmation posts stock. Holders of that permission may record and confirm in one
 * step (the default when {@code draft} is not set). Holders of only {@code store.receipt.create} record drafts for a
 * receiving officer to check and confirm.
 *
 * <p>Each line keeps what was ordered, what physically arrived, and what was refused as damaged or rejected; only the
 * accepted quantity (received - damaged - rejected) goes into available stock as a GOODS_RECEIVED movement. The item's
 * cost becomes the weighted average of the stock already held (in every store) and the accepted delivery. One supplier
 * invoice is processed once.
 */
@Service
public class GoodsReceiptService {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm");

    private final GoodsReceiptRepository receiptRepository;
    private final StoreItemRepository itemRepository;
    private final StoreUnitRepository unitRepository;
    private final StoreBalanceRepository balanceRepository;
    private final CatalogService catalog;
    private final StoreLocationService locations;
    private final StockLedgerService ledger;
    private final DocumentNumberService numbers;
    private final StoreLookups lookups;
    private final StoreAuditService audit;
    private final SupplierService suppliers;
    private final StoreDocumentService documents;
    private final UserRepository userRepository;
    private final ZoneId zone;

    private com.restaurantmanager.core.store.common.StoreNotifier notifier;

    @org.springframework.beans.factory.annotation.Autowired
    void setNotifier(com.restaurantmanager.core.store.common.StoreNotifier notifier) {
        this.notifier = notifier;
    }

    public GoodsReceiptService(GoodsReceiptRepository receiptRepository, StoreItemRepository itemRepository,
                               StoreUnitRepository unitRepository, StoreBalanceRepository balanceRepository,
                               CatalogService catalog, StoreLocationService locations, StockLedgerService ledger,
                               DocumentNumberService numbers, StoreLookups lookups, StoreAuditService audit,
                               SupplierService suppliers, StoreDocumentService documents, UserRepository userRepository,
                               @Value("${app.timezone:Africa/Accra}") String timezone) {
        this.receiptRepository = receiptRepository;
        this.itemRepository = itemRepository;
        this.unitRepository = unitRepository;
        this.balanceRepository = balanceRepository;
        this.catalog = catalog;
        this.locations = locations;
        this.ledger = ledger;
        this.numbers = numbers;
        this.lookups = lookups;
        this.audit = audit;
        this.suppliers = suppliers;
        this.documents = documents;
        this.userRepository = userRepository;
        this.zone = ZoneId.of(timezone);
    }

    // ------------------------------------------------------------ record, edit, confirm, cancel

    /** Records a delivery; unless {@code draft} is true it is confirmed at once. The same {@code requestKey} twice records it once. */
    @Transactional
    public ReceiptView receive(StoreAccess access, ReceiptRequest request) {
        boolean draft = Boolean.TRUE.equals(request.draft());
        if (draft) {
            requireRecord(access);
        } else {
            access.require(StorePermission.STOCK_RECEIVE);
        }
        String key = request.requestKey().trim();
        var earlier = receiptRepository.findByRequestKey(key);
        if (earlier.isPresent()) {
            return view(earlier.get());
        }
        StoreEntity store = operableStore(access, request.storeId());

        GoodsReceiptEntity receipt = new GoodsReceiptEntity();
        receipt.setReceiptNo(numbers.next(DocumentType.GOODS_RECEIPT));
        receipt.setStoreId(store.getId());
        receipt.setBranchId(store.getBranchId());
        receipt.setRequestKey(key);
        receipt.setRecordedBy(access.userId());
        receipt.setReceivedAt(Instant.now());
        receipt.setStatus(ReceiptStatus.DRAFT);
        fill(access, receipt, request);
        GoodsReceiptEntity saved = receiptRepository.saveAndFlush(receipt);
        auditRecord(access, saved, "recorded", null);
        if (!draft) {
            confirmInternal(access, saved, store);
        } else {
            notifier.deliveryAwaitingConfirmation(saved, access.userId());
        }
        return view(saved);
    }

    /** Changes a draft (header and lines). Only the person who recorded it, or a receiving officer, may. */
    @Transactional
    public ReceiptView update(StoreAccess access, UUID id, ReceiptRequest request) {
        requireRecord(access);
        GoodsReceiptEntity receipt = visible(access, id);
        checkVersion(receipt, request.version());
        requireDraft(receipt, "edited");
        if (!access.isSelf(receipt.getRecordedBy()) && !access.has(StorePermission.STOCK_RECEIVE)) {
            throw new ApiException(403, "Only the person who recorded this delivery or a receiving officer can change it");
        }
        StoreEntity store = operableStore(access, request.storeId());
        receipt.setStoreId(store.getId());
        receipt.setBranchId(store.getBranchId());
        receipt.getItems().clear();
        receiptRepository.flush();
        fill(access, receipt, request);
        GoodsReceiptEntity saved = receiptRepository.saveAndFlush(receipt);
        auditRecord(access, saved, "edited", null);
        return view(saved);
    }

    /** Posts the accepted quantities to stock. Final: a confirmed note never changes. */
    @Transactional
    public ReceiptView confirm(StoreAccess access, UUID id, Long version) {
        access.require(StorePermission.STOCK_RECEIVE);
        GoodsReceiptEntity receipt = visible(access, id);
        checkVersion(receipt, version);
        requireDraft(receipt, "confirmed");
        StoreEntity store = operableStore(access, receipt.getStoreId());
        SupplierEntity supplier = suppliers.get(receipt.getSupplierId());
        if (!supplier.isActive()) {
            throw new ApiException(400, supplier.getName() + " is deactivated: reactivate the supplier or cancel this delivery");
        }
        checkInvoiceUnused(receipt.getSupplierId(), receipt.getInvoiceNo(), receipt.getId());
        confirmInternal(access, receipt, store);
        return view(receipt);
    }

    @Transactional
    public ReceiptView cancel(StoreAccess access, UUID id, CancelRequest request) {
        requireRecord(access);
        GoodsReceiptEntity receipt = visible(access, id);
        checkVersion(receipt, request.version());
        requireDraft(receipt, "cancelled");
        if (!access.isSelf(receipt.getRecordedBy()) && !access.has(StorePermission.STOCK_RECEIVE)) {
            throw new ApiException(403, "Only the person who recorded this delivery or a receiving officer can cancel it");
        }
        String reason = Texts.required(request.reason(), "A reason for cancelling");
        receipt.setStatus(ReceiptStatus.CANCELLED);
        receipt.setCancelledBy(access.userId());
        receipt.setCancelledAt(Instant.now());
        receipt.setCancelReason(reason);
        receiptRepository.saveAndFlush(receipt);
        Map<String, Object> meta = baseMeta(receipt);
        meta.put("reason", reason);
        audit.log(access.userId(), AuditAction.STORE_RECEIPT_CANCELLED, "StoreGoodsReceipt", receipt.getId(), meta);
        return view(receipt);
    }

    private void confirmInternal(StoreAccess access, GoodsReceiptEntity receipt, StoreEntity store) {
        Set<UUID> itemIds = receipt.getItems().stream().map(GoodsReceiptItemEntity::getItemId).collect(Collectors.toSet());
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        Map<UUID, StoreBalanceEntity> locked = ledger.lock(store, itemIds, true);
        SupplierEntity supplier = suppliers.get(receipt.getSupplierId());
        String from = "From " + supplier.getName() + (receipt.getInvoiceNo() == null ? "" : " (invoice " + receipt.getInvoiceNo() + ")");
        for (GoodsReceiptItemEntity row : receipt.getItems()) {
            if (row.getQuantityBase().signum() <= 0) {
                continue; // nothing accepted on this line: the discrepancy is on the note, nothing enters stock
            }
            StoreItemEntity item = items.get(row.getItemId());
            if (!item.isActive()) {
                throw new ApiException(400, item.getName() + " is inactive");
            }
            BigDecimal base = row.getQuantityBase();
            BigDecimal costBase = row.getUnitCostBase();
            // Weighted average over everything already held (every store, every state) plus the accepted delivery.
            BigDecimal onHand = balanceRepository.findByItemId(item.getId()).stream()
                    .map(b -> b.getAvailable().add(b.getQuarantine()).add(b.getOnLoan()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal oldCost = item.getCostPrice();
            BigDecimal newCost = oldCost == null || onHand.signum() <= 0 ? costBase
                    : oldCost.multiply(onHand).add(costBase.multiply(base)).divide(onHand.add(base), 4, RoundingMode.HALF_UP);
            item.setCostPrice(newCost);
            itemRepository.save(item);
            String note = from + (row.getBatchNo() == null ? "" : ", batch " + row.getBatchNo())
                    + (row.getExpiryDate() == null ? "" : ", expires " + row.getExpiryDate());
            ledger.post(store, locked.get(item.getId()), StockState.AVAILABLE, base, costBase,
                    new StockLedgerService.Posting(MovementType.GOODS_RECEIVED, "GOODS_RECEIPT", receipt.getId(), receipt.getReceiptNo(),
                            null, note, access.userId()));
        }
        receipt.setStatus(ReceiptStatus.CONFIRMED);
        receipt.setConfirmedBy(access.userId());
        receipt.setConfirmedAt(Instant.now());
        receiptRepository.saveAndFlush(receipt);

        Map<String, Object> meta = baseMeta(receipt);
        meta.put("store", store.getName());
        meta.put("lines", receipt.getItems().size());
        meta.put("totalValue", receipt.getTotalValue());
        meta.put("receivedBy", lookups.userNames(List.of(receipt.getReceivedBy())).get(receipt.getReceivedBy()));
        List<String> discrepancies = receipt.getItems().stream().map(this::discrepancy).filter(Objects::nonNull).toList();
        if (!discrepancies.isEmpty()) meta.put("discrepancies", discrepancies);
        audit.log(access.userId(), AuditAction.STORE_GOODS_RECEIVED, "StoreGoodsReceipt", receipt.getId(), meta);
        notifier.deliveryDiscrepancy(receipt, discrepancies, access.userId());
    }

    /** Sets the header and lines of a draft from the request, checking every rule that does not need stock. */
    private void fill(StoreAccess access, GoodsReceiptEntity receipt, ReceiptRequest request) {
        SupplierEntity supplier = suppliers.resolveForDelivery(access, request.supplierId(), request.supplier());
        String invoice = Texts.trimToNull(request.invoiceNo() != null ? request.invoiceNo() : request.supplierReference());
        receipt.setSupplierId(supplier.getId());
        receipt.setSupplier(supplier.getName());
        receipt.setInvoiceNo(invoice);
        receipt.setSupplierReference(invoice);
        receipt.setDeliveryNoteNo(Texts.trimToNull(request.deliveryNoteNo()));
        checkInvoiceUnused(supplier.getId(), invoice, receipt.getId());
        LocalDate today = LocalDate.now(zone);
        LocalDate receivedOn = request.receivedOn() == null ? today : request.receivedOn();
        if (receivedOn.isAfter(today)) {
            throw new ApiException(400, "The date received cannot be in the future");
        }
        receipt.setReceivedOn(receivedOn);
        receipt.setReceivedBy(receiver(access, request.receivedById()));
        receipt.setNotes(Texts.trimToNull(request.notes()));

        Set<UUID> itemIds = new HashSet<>();
        for (ReceiptLine line : request.lines()) {
            if (!itemIds.add(line.itemId())) {
                throw new ApiException(400, "Each item may appear once on a goods received note");
            }
        }
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        if (items.size() != itemIds.size()) {
            throw new ApiException(404, "Item not found");
        }
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal anyReceived = BigDecimal.ZERO;
        int lineNo = 0;
        for (ReceiptLine line : request.lines()) {
            StoreItemEntity item = items.get(line.itemId());
            if (!item.isActive()) {
                throw new ApiException(400, item.getName() + " is inactive");
            }
            UUID unitId = line.unitId() == null ? item.getBaseUnit().getId() : line.unitId();
            BigDecimal received = line.quantityReceived() != null ? line.quantityReceived() : line.quantity();
            if (received == null) {
                throw new ApiException(400, "Enter the quantity of " + item.getName() + " that arrived");
            }
            BigDecimal damaged = line.quantityDamaged() == null ? BigDecimal.ZERO : line.quantityDamaged();
            BigDecimal rejected = line.quantityRejected() == null ? BigDecimal.ZERO : line.quantityRejected();
            BigDecimal accepted = received.subtract(damaged).subtract(rejected);
            if (accepted.signum() < 0) {
                throw new ApiException(400, "More " + item.getName() + " is marked damaged or rejected than arrived");
            }
            BigDecimal base = accepted.signum() == 0 ? BigDecimal.ZERO
                    : catalog.toBase(item, unitId, accepted, item.getName() + " accepted quantity");
            // Every quantity must be expressible in the unit; the first positive one also gives base units per entered unit.
            BigDecimal perUnitBase = null;
            for (BigDecimal q : new BigDecimal[]{accepted, received, damaged, rejected, line.quantityOrdered()}) {
                if (q != null && q.signum() > 0) {
                    BigDecimal inBase = catalog.toBase(item, unitId, q, item.getName() + " quantity");
                    if (perUnitBase == null) perUnitBase = inBase.divide(q, 8, RoundingMode.HALF_UP);
                }
            }
            String batch = Texts.trimToNull(line.batchNo());
            if (accepted.signum() > 0 && item.isBatchTracked() && batch == null) {
                throw new ApiException(400, "Enter the batch number of " + item.getName());
            }
            if (accepted.signum() > 0 && item.isExpiryTracked() && line.expiryDate() == null) {
                throw new ApiException(400, "Enter the expiry date of " + item.getName());
            }
            if (accepted.signum() > 0 && line.expiryDate() != null && line.expiryDate().isBefore(receivedOn)) {
                throw new ApiException(400, item.getName() + " has already expired: record it as rejected instead");
            }
            BigDecimal unitCost = line.unitCost() == null ? BigDecimal.ZERO : line.unitCost();
            BigDecimal lineValue = unitCost.multiply(accepted).setScale(2, RoundingMode.HALF_UP);

            GoodsReceiptItemEntity row = new GoodsReceiptItemEntity();
            row.setLineNo(++lineNo);
            row.setItemId(item.getId());
            row.setUnitId(unitId);
            row.setQuantity(accepted);
            row.setQuantityBase(base);
            row.setQuantityOrdered(line.quantityOrdered());
            row.setQuantityReceived(received);
            row.setQuantityDamaged(damaged);
            row.setQuantityRejected(rejected);
            row.setUnitCost(unitCost.setScale(4, RoundingMode.HALF_UP));
            row.setUnitCostBase(perUnitBase == null ? unitCost.setScale(4, RoundingMode.HALF_UP) : unitCost.divide(perUnitBase, 4, RoundingMode.HALF_UP));
            row.setLineValue(lineValue);
            row.setBatchNo(batch);
            row.setExpiryDate(line.expiryDate());
            row.setRemarks(Texts.trimToNull(line.remarks()));
            receipt.addItem(row);
            total = total.add(lineValue);
            anyReceived = anyReceived.add(received);
        }
        if (anyReceived.signum() <= 0) {
            throw new ApiException(400, "Nothing arrived on this delivery: there is nothing to receive");
        }
        receipt.setTotalValue(total);
    }

    private UUID receiver(StoreAccess access, UUID receivedById) {
        if (receivedById == null || access.isSelf(receivedById)) {
            return access.userId();
        }
        UserEntity user = userRepository.findById(receivedById).filter(UserEntity::isActive)
                .orElseThrow(() -> new ApiException(404, "The person who received the delivery was not found"));
        if (user.getRole() == Role.CUSTOMER) {
            throw new ApiException(400, "Deliveries are received by staff");
        }
        return user.getId();
    }

    private void checkInvoiceUnused(UUID supplierId, String invoiceNo, UUID self) {
        if (invoiceNo == null) return;
        receiptRepository.findBySupplierIdAndInvoiceNoIgnoreCaseAndStatusNot(supplierId, invoiceNo, ReceiptStatus.CANCELLED).stream()
                .filter(r -> !r.getId().equals(self))
                .findFirst()
                .ifPresent(r -> {
                    throw new ApiException(409, "Invoice " + invoiceNo + " from " + r.getSupplier() + " is already on " + r.getReceiptNo());
                });
    }

    private StoreEntity operableStore(StoreAccess access, UUID storeId) {
        StoreEntity store = locations.visibleStore(access, storeId);
        access.assertOperate(store);
        if (!store.isActive()) {
            throw new ApiException(400, store.getName() + " is closed");
        }
        return store;
    }

    private static void requireRecord(StoreAccess access) {
        if (!access.has(StorePermission.STOCK_RECEIVE) && !access.has(StorePermission.RECEIPT_CREATE)) {
            throw new ApiException(403, "You do not have permission to record supplier deliveries");
        }
    }

    private static void requireDraft(GoodsReceiptEntity receipt, String verb) {
        if (receipt.getStatus() != ReceiptStatus.DRAFT) {
            throw new ApiException(409, "Only a draft delivery can be " + verb + "; " + receipt.getReceiptNo() + " is "
                    + receipt.getStatus().name().toLowerCase());
        }
    }

    private static void checkVersion(GoodsReceiptEntity receipt, Long version) {
        if (version != null && version != receipt.getVersion()) {
            throw new ApiException(409, "This delivery changed since you opened it. Reload it and try again");
        }
    }

    private void auditRecord(StoreAccess access, GoodsReceiptEntity receipt, String change, String comment) {
        Map<String, Object> meta = baseMeta(receipt);
        meta.put("change", change);
        meta.put("lines", receipt.getItems().size());
        if (comment != null) meta.put("comment", comment);
        audit.log(access.userId(), AuditAction.STORE_RECEIPT_RECORDED, "StoreGoodsReceipt", receipt.getId(), meta);
    }

    private static Map<String, Object> baseMeta(GoodsReceiptEntity receipt) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("receipt", receipt.getReceiptNo());
        meta.put("supplier", receipt.getSupplier());
        if (receipt.getInvoiceNo() != null) meta.put("invoice", receipt.getInvoiceNo());
        if (receipt.getDeliveryNoteNo() != null) meta.put("deliveryNote", receipt.getDeliveryNoteNo());
        meta.put("status", receipt.getStatus().name());
        return meta;
    }

    private String discrepancy(GoodsReceiptItemEntity row) {
        BigDecimal missing = missing(row);
        if (row.getQuantityDamaged().signum() == 0 && row.getQuantityRejected().signum() == 0 && missing.signum() == 0) return null;
        StoreItemEntity item = itemRepository.findById(row.getItemId()).orElse(null);
        String name = item == null ? "Line " + row.getLineNo() : item.getName();
        List<String> parts = new ArrayList<>();
        if (missing.signum() > 0) parts.add(Quantities.plain(missing) + " missing");
        if (row.getQuantityDamaged().signum() > 0) parts.add(Quantities.plain(row.getQuantityDamaged()) + " damaged");
        if (row.getQuantityRejected().signum() > 0) parts.add(Quantities.plain(row.getQuantityRejected()) + " rejected");
        return name + ": " + String.join(", ", parts);
    }

    private static BigDecimal missing(GoodsReceiptItemEntity row) {
        if (row.getQuantityOrdered() == null || row.getQuantityReceived() == null) return BigDecimal.ZERO;
        BigDecimal m = row.getQuantityOrdered().subtract(row.getQuantityReceived());
        return m.signum() > 0 ? m : BigDecimal.ZERO;
    }

    // ------------------------------------------------------------ documents

    /** Attaches the supplier's invoice, delivery note or another paper. Allowed while a draft, and to receiving officers later. */
    @Transactional
    public ReceiptView attach(StoreAccess access, UUID id, Kind kind, byte[] content, String fileName) {
        requireRecord(access);
        GoodsReceiptEntity receipt = visible(access, id);
        if (kind == null || kind == Kind.SIGNED_WAYBILL) {
            throw new ApiException(400, "Choose whether this is the invoice, the delivery note or another document");
        }
        boolean draft = receipt.getStatus() == ReceiptStatus.DRAFT;
        if (!access.has(StorePermission.STOCK_RECEIVE) && !(draft && access.isSelf(receipt.getRecordedBy()))) {
            throw new ApiException(403, "Only a receiving officer can add documents to this delivery");
        }
        if (receipt.getStatus() == ReceiptStatus.CANCELLED) {
            throw new ApiException(409, "This delivery was cancelled");
        }
        StoreDocumentEntity doc = documents.attach(OwnerType.GOODS_RECEIPT, receipt.getId(), kind, content, fileName, access.userId());
        Map<String, Object> meta = baseMeta(receipt);
        meta.put("document", doc.getFileName());
        meta.put("kind", kind.name());
        meta.put("sha256", doc.getSha256());
        audit.log(access.userId(), AuditAction.STORE_DOCUMENT_UPLOADED, "StoreGoodsReceipt", receipt.getId(), meta);
        return view(receipt);
    }

    @Transactional(readOnly = true)
    public StoreDocumentService.Download document(StoreAccess access, UUID id, UUID documentId) {
        GoodsReceiptEntity receipt = visible(access, id);
        return documents.read(documents.owned(OwnerType.GOODS_RECEIPT, receipt.getId(), documentId));
    }

    // ------------------------------------------------------------ reading

    @Transactional(readOnly = true)
    public PageResult<ReceiptView> list(StoreAccess access, ReceiptFilter f, Integer page, Integer size) {
        return PageResult.of(all(access, f), page, size);
    }

    @Transactional(readOnly = true)
    public List<ReceiptView> all(StoreAccess access, ReceiptFilter f) {
        requireView(access);
        return filtered(access, f).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<GoodsReceiptEntity> filtered(StoreAccess access, ReceiptFilter f) {
        String q = f.q() == null ? null : f.q().trim().toLowerCase();
        return receiptRepository.findAllByOrderByReceivedAtDesc().stream()
                .filter(r -> access.canSeeBranch(r.getBranchId()))
                .filter(r -> f.branchId() == null || f.branchId().equals(r.getBranchId()))
                .filter(r -> f.storeId() == null || f.storeId().equals(r.getStoreId()))
                .filter(r -> f.supplierId() == null || f.supplierId().equals(r.getSupplierId()))
                .filter(r -> f.status() == null || f.status() == r.getStatus())
                .filter(r -> f.from() == null || !day(r).isBefore(f.from()))
                .filter(r -> f.to() == null || !day(r).isAfter(f.to()))
                .filter(r -> q == null || q.isEmpty() || r.getReceiptNo().toLowerCase().contains(q)
                        || Texts.containsIgnoreCase(r.getSupplier(), q) || Texts.containsIgnoreCase(r.getInvoiceNo(), q)
                        || Texts.containsIgnoreCase(r.getDeliveryNoteNo(), q))
                .toList();
    }

    private LocalDate day(GoodsReceiptEntity r) {
        return r.getReceivedOn() != null ? r.getReceivedOn() : r.getReceivedAt().atZone(zone).toLocalDate();
    }

    @Transactional(readOnly = true)
    public ReceiptView get(StoreAccess access, UUID id) {
        return view(visible(access, id));
    }

    private GoodsReceiptEntity visible(StoreAccess access, UUID id) {
        requireView(access);
        GoodsReceiptEntity r = receiptRepository.findById(id).orElseThrow(() -> new ApiException(404, "Goods received note not found"));
        if (!access.canSeeBranch(r.getBranchId())) {
            throw new ApiException(404, "Goods received note not found");
        }
        return r;
    }

    private static void requireView(StoreAccess access) {
        if (!access.has(StorePermission.VIEW) && !access.has(StorePermission.STOCK_RECEIVE) && !access.has(StorePermission.RECEIPT_CREATE)
                && !access.has(StorePermission.SUPPLIER_VIEW) && !access.has(StorePermission.REPORTS_VIEW)
                && !access.has(StorePermission.AUDIT_VIEW)) {
            throw new ApiException(403, "You do not have access to goods received notes");
        }
    }

    ReceiptView view(GoodsReceiptEntity r) {
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(r.getItems().stream().map(GoodsReceiptItemEntity::getItemId).toList())
                .stream().collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        Map<UUID, StoreUnitEntity> units = unitRepository.findAllById(r.getItems().stream().map(GoodsReceiptItemEntity::getUnitId).toList())
                .stream().collect(Collectors.toMap(StoreUnitEntity::getId, Function.identity()));
        StoreEntity store = locations.store(r.getStoreId());
        Map<UUID, String> names = lookups.userNames(Stream.of(r.getReceivedBy(), r.getRecordedBy(), r.getConfirmedBy(), r.getCancelledBy())
                .filter(Objects::nonNull).toList());
        List<ReceiptLineView> lines = r.getItems().stream().map(i -> {
            StoreItemEntity item = items.get(i.getItemId());
            StoreUnitEntity unit = units.get(i.getUnitId());
            return new ReceiptLineView(i.getLineNo(), i.getItemId(), item == null ? null : item.getSku(), item == null ? null : item.getName(),
                    i.getUnitId(), unit == null ? null : unit.getCode(), i.getQuantity(), i.getQuantityBase(),
                    item == null ? null : item.getBaseUnit().getCode(), i.getUnitCost(), i.getUnitCostBase(), i.getLineValue(),
                    item != null && item.getIngredientId() != null, i.getQuantityOrdered(), i.getQuantityReceived(),
                    i.getQuantityDamaged(), i.getQuantityRejected(), missing(i), i.getBatchNo(), i.getExpiryDate(), i.getRemarks());
        }).toList();
        List<DocumentView> docs = documents.views(documents.of(OwnerType.GOODS_RECEIPT, r.getId()));
        boolean discrepancies = r.getItems().stream().anyMatch(i -> i.getQuantityDamaged().signum() > 0
                || i.getQuantityRejected().signum() > 0 || missing(i).signum() > 0);
        return new ReceiptView(r.getId(), r.getReceiptNo(), r.getStatus().name(), r.getStoreId(), store.getName(), r.getBranchId(),
                r.getBranchId() == null ? null : lookups.branchNames().get(r.getBranchId()), r.getSupplierId(), r.getSupplier(),
                r.getInvoiceNo(), r.getInvoiceNo(), r.getDeliveryNoteNo(), r.getReceivedOn(), r.getNotes(), r.getTotalValue(),
                r.getReceivedBy(), names.get(r.getReceivedBy()), r.getReceivedAt(), r.getRecordedBy(), names.get(r.getRecordedBy()),
                r.getConfirmedBy(), r.getConfirmedBy() == null ? null : names.get(r.getConfirmedBy()), r.getConfirmedAt(),
                r.getCancelledBy() == null ? null : names.get(r.getCancelledBy()), r.getCancelledAt(), r.getCancelReason(),
                discrepancies, r.getVersion(), lines, docs);
    }

    // ------------------------------------------------------------ document (PDF)

    /** The goods received note as a printable PDF: header, every line with its discrepancies, and who received and confirmed. */
    @Transactional(readOnly = true)
    public byte[] pdf(StoreAccess access, UUID id) {
        ReceiptView r = get(access, id);
        PdfTableDocument doc = new PdfTableDocument("KENVO - Goods received note " + r.number(), true)
                .subtitle(r.storeName() + (r.branchName() == null ? "" : " · " + r.branchName()))
                .subtitle("Status: " + r.status().toLowerCase() + (r.discrepancies() ? " · with discrepancies" : ""))
                .summary("Supplier", r.supplier())
                .summary("Supplier invoice", nz(r.invoiceNo()))
                .summary("Delivery note", nz(r.deliveryNoteNo()))
                .summary("Date received", r.receivedOn() == null ? "-" : DAY.format(r.receivedOn()))
                .summary("Received by", nz(r.receivedByName()))
                .summary("Recorded by", nz(r.recordedByName()) + " · " + DAY_TIME.format(r.receivedAt().atZone(zone)))
                .summary("Confirmed by", r.confirmedAt() == null ? "Not confirmed" : nz(r.confirmedByName()) + " · "
                        + DAY_TIME.format(r.confirmedAt().atZone(zone)))
                .summary("Total cost", r.totalValue().setScale(2, RoundingMode.HALF_UP).toPlainString())
                .columns(new String[]{"#", "Code", "Item", "Unit", "Ordered", "Received", "Damaged", "Rejected", "Missing", "Accepted",
                        "Unit cost", "Total", "Batch", "Expiry", "Remarks"},
                        new double[]{2, 5, 12, 3, 4, 4, 4, 4, 4, 4, 5, 5, 5, 5, 10});
        for (ReceiptLineView l : r.lines()) {
            doc.row(List.of(l.lineNo(), nz(l.sku()), nz(l.itemName()), nz(l.unitCode()), plain(l.quantityOrdered()), plain(l.quantityReceived()),
                    plain(l.quantityDamaged()), plain(l.quantityRejected()), plain(l.quantityMissing()), plain(l.quantity()),
                    l.unitCost().setScale(2, RoundingMode.HALF_UP).toPlainString(), l.lineValue().toPlainString(), nz(l.batchNo()),
                    l.expiryDate() == null ? "-" : DAY.format(l.expiryDate()), nz(l.remarks())));
        }
        doc.subtitle("Received by (signature): ______________________    Confirmed by (signature): ______________________");
        return doc.toBytes();
    }

    private static String plain(BigDecimal v) {
        return v == null ? "-" : Quantities.plain(v);
    }

    private static String nz(String s) {
        return s == null || s.isBlank() ? "-" : s;
    }

    // ------------------------------------------------------------ API types

    public record ReceiptLine(@NotNull UUID itemId, UUID unitId,
                              /** Accepted-into-stock quantity in older clients; read as the quantity received when that is absent. */
                              @DecimalMin("0") BigDecimal quantity,
                              @DecimalMin("0") BigDecimal quantityOrdered,
                              @DecimalMin("0") BigDecimal quantityReceived,
                              @DecimalMin("0") BigDecimal quantityDamaged,
                              @DecimalMin("0") BigDecimal quantityRejected,
                              @NotNull @DecimalMin("0") BigDecimal unitCost,
                              @Size(max = 60) String batchNo,
                              LocalDate expiryDate,
                              @Size(max = 500) String remarks) {
        public ReceiptLine(UUID itemId, UUID unitId, BigDecimal quantity, BigDecimal unitCost) {
            this(itemId, unitId, quantity, null, null, null, null, unitCost, null, null, null);
        }
    }

    public record ReceiptRequest(@NotBlank @Size(max = 80) String requestKey,
                                 @NotNull UUID storeId,
                                 UUID supplierId,
                                 /** A supplier's name: used when no supplierId is given. */
                                 @Size(max = 160) String supplier,
                                 /** Older name for the invoice number. */
                                 @Size(max = 80) String supplierReference,
                                 @Size(max = 80) String invoiceNo,
                                 @Size(max = 80) String deliveryNoteNo,
                                 LocalDate receivedOn,
                                 UUID receivedById,
                                 @Size(max = 1000) String notes,
                                 Boolean draft,
                                 Long version,
                                 @NotEmpty @Size(max = 200) List<@Valid ReceiptLine> lines) {}

    public record CancelRequest(@Size(max = 500) String reason, Long version) {}

    public record ReceiptFilter(UUID branchId, UUID storeId, UUID supplierId, ReceiptStatus status, LocalDate from, LocalDate to, String q) {
        public ReceiptFilter(UUID branchId, UUID storeId, LocalDate from, LocalDate to, String q) {
            this(branchId, storeId, null, null, from, to, q);
        }
    }

    public record ReceiptLineView(int lineNo, UUID itemId, String sku, String itemName, UUID unitId, String unitCode, BigDecimal quantity,
                                  BigDecimal quantityBase, String baseUnitCode, BigDecimal unitCost, BigDecimal unitCostBase,
                                  BigDecimal lineValue, boolean suppliesKitchen, BigDecimal quantityOrdered, BigDecimal quantityReceived,
                                  BigDecimal quantityDamaged, BigDecimal quantityRejected, BigDecimal quantityMissing, String batchNo,
                                  LocalDate expiryDate, String remarks) {}

    public record ReceiptView(UUID id, String number, String status, UUID storeId, String storeName, UUID branchId, String branchName,
                              UUID supplierId, String supplier, String supplierReference, String invoiceNo, String deliveryNoteNo,
                              LocalDate receivedOn, String notes, BigDecimal totalValue, UUID receivedById, String receivedByName,
                              Instant receivedAt, UUID recordedById, String recordedByName, UUID confirmedById, String confirmedByName,
                              Instant confirmedAt, String cancelledByName, Instant cancelledAt, String cancelReason,
                              boolean discrepancies, long version, List<ReceiptLineView> lines, List<DocumentView> documents) {}
}
