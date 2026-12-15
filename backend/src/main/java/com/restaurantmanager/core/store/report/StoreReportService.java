package com.restaurantmanager.core.store.report;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.reporting.PdfTableDocument;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.ledger.MovementType;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.ledger.StockQueryService;
import com.restaurantmanager.core.store.ledger.StockQueryService.BalanceFilter;
import com.restaurantmanager.core.store.ledger.StockQueryService.BalanceView;
import com.restaurantmanager.core.store.ledger.StockQueryService.MovementFilter;
import com.restaurantmanager.core.store.ledger.StockQueryService.StockStatus;
import com.restaurantmanager.core.store.requisition.RequisitionService;
import com.restaurantmanager.core.store.requisition.RequisitionService.RequisitionSummary;
import com.restaurantmanager.core.store.returns.ReturnService;
import com.restaurantmanager.core.store.returns.ReturnService.ObligationFilter;
import com.restaurantmanager.core.store.returns.WriteOffService;
import com.restaurantmanager.core.store.waybill.WaybillService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Store reports. Each report is one table built from the same permission-scoped queries as the screens, so an export
 * never shows more than the user could see on the page.
 */
@Service
public class StoreReportService {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public enum ReportType {
        STOCK_BALANCE("Stock balance"),
        LOW_STOCK("Low and out of stock"),
        OUT_OF_STOCK("Out of stock items"),
        VALUATION("Stock valuation by category"),
        MOVEMENTS("Stock movement ledger"),
        RECEIPTS("Stock received by supplier"),
        SUPPLIERS("Supplier transaction history"),
        ISSUED_BY_DEPARTMENT("Stock issued by department"),
        ADJUSTMENTS("Stock adjustments"),
        DAMAGED_EXPIRED("Damaged and expired stock"),
        OUTSTANDING_WAYBILLS("Outstanding signed waybills"),
        REQUISITIONS("Requisitions"),
        ISSUES("Stock issues (waybills)"),
        OUTSTANDING_RETURNABLES("Outstanding returnable items"),
        OVERDUE_RETURNABLES("Overdue returnable items"),
        RETURNS("Returns received"),
        WRITE_OFFS("Write-offs"),
        QUARANTINE("Quarantined stock");

        public final String title;

        ReportType(String title) {
            this.title = title;
        }
    }

    public enum Format { CSV, XLSX, PDF }

    public record Filter(UUID branchId, UUID storeId, UUID departmentId, UUID categoryId, LocalDate from, LocalDate to,
                         UUID supplierId, UUID itemId, MovementType movementType) {
        public Filter(UUID branchId, UUID storeId, UUID departmentId, UUID categoryId, LocalDate from, LocalDate to) {
            this(branchId, storeId, departmentId, categoryId, from, to, null, null, null);
        }
    }

    public record Table(String title, List<String> subtitle, List<String> columns, List<List<Object>> rows,
                        List<String> totals) {}

    public record ReportFile(String filename, String contentType, byte[] content) {}

    public record ReportInfo(ReportType type, String title, boolean dated) {}

    private final StockQueryService stock;
    private final RequisitionService requisitions;
    private final WaybillService waybills;
    private final ReturnService returns;
    private final WriteOffService writeOffs;
    private final GoodsReceiptService receipts;

    public StoreReportService(StockQueryService stock, RequisitionService requisitions, WaybillService waybills,
                              ReturnService returns, WriteOffService writeOffs, GoodsReceiptService receipts) {
        this.receipts = receipts;
        this.stock = stock;
        this.requisitions = requisitions;
        this.waybills = waybills;
        this.returns = returns;
        this.writeOffs = writeOffs;
    }

    public List<ReportInfo> catalogue() {
        return Arrays.stream(ReportType.values()).map(t -> new ReportInfo(t, t.title, dated(t))).toList();
    }

    private static boolean dated(ReportType t) {
        return switch (t) {
            case MOVEMENTS, REQUISITIONS, ISSUES, RETURNS, WRITE_OFFS, RECEIPTS, SUPPLIERS, ISSUED_BY_DEPARTMENT, ADJUSTMENTS,
                 DAMAGED_EXPIRED -> true;
            default -> false;
        };
    }

    @Transactional(readOnly = true)
    public Table build(StoreAccess access, ReportType type, Filter f) {
        if (!access.has(StorePermission.REPORTS_VIEW) && !access.has(StorePermission.AUDIT_VIEW)) {
            throw new ApiException(403, "You do not have access to store reports");
        }
        ZoneId zone = requisitions.zone();
        LocalDate to = f.to() == null ? requisitions.today() : f.to();
        LocalDate from = f.from() == null ? to.minusDays(29) : f.from();
        if (from.isAfter(to)) {
            throw new ApiException(400, "The start date is after the end date");
        }
        List<String> subtitle = new ArrayList<>();
        subtitle.add(dated(type) ? "Period " + from + " to " + to : "As at " + DATE_TIME.format(Instant.now().atZone(zone)));
        List<List<Object>> rows = new ArrayList<>();
        List<String> totals = new ArrayList<>();
        List<String> columns;
        switch (type) {
            case STOCK_BALANCE, LOW_STOCK, OUT_OF_STOCK, QUARANTINE -> {
                columns = List.of("Store", "SKU", "Item", "Category", "Unit", "Class", "Available", "Quarantine", "On loan",
                        "Unit cost (GHS)", "Value (GHS)", "Status");
                List<BalanceView> balances = stock.allBalances(access, new BalanceFilter(f.branchId(), f.storeId(), f.categoryId(),
                        null, null, type == ReportType.QUARANTINE));
                BigDecimal value = BigDecimal.ZERO;
                for (BalanceView b : balances) {
                    if (type == ReportType.LOW_STOCK && b.status() == StockStatus.OK) continue;
                    if (type == ReportType.OUT_OF_STOCK && b.status() != StockStatus.OUT) continue;
                    if (f.itemId() != null && !f.itemId().equals(b.itemId())) continue;
                    if (type == ReportType.STOCK_BALANCE && b.available().signum() == 0 && b.quarantine().signum() == 0
                            && b.onLoan().signum() == 0) continue;
                    rows.add(List.of(b.storeName(), b.sku(), b.itemName(), nz(b.categoryName()), b.unitCode(), label(b.classification()),
                            b.available(), b.quarantine(), b.onLoan(), num(b.unitCost()), num(b.value()), label(b.status())));
                    if (b.value() != null) value = value.add(b.value());
                }
                totals.add("Lines: " + rows.size());
                if (type == ReportType.STOCK_BALANCE) totals.add("Available stock value: GHS " + money(value));
            }
            case VALUATION -> {
                columns = List.of("Category", "Items", "Available qty lines", "Value (GHS)");
                List<BalanceView> balances = stock.allBalances(access, new BalanceFilter(f.branchId(), f.storeId(), f.categoryId(),
                        null, null, false));
                java.util.Map<String, BigDecimal> value = new java.util.TreeMap<>();
                java.util.Map<String, java.util.Set<UUID>> itemSets = new java.util.TreeMap<>();
                java.util.Map<String, Integer> lines = new java.util.TreeMap<>();
                for (BalanceView b : balances) {
                    String c = nz(b.categoryName());
                    value.merge(c, b.value() == null ? BigDecimal.ZERO : b.value(), BigDecimal::add);
                    itemSets.computeIfAbsent(c, k -> new java.util.HashSet<>()).add(b.itemId());
                    if (b.available().signum() > 0) lines.merge(c, 1, Integer::sum);
                }
                BigDecimal total = BigDecimal.ZERO;
                for (var e : value.entrySet()) {
                    rows.add(List.of(e.getKey(), itemSets.get(e.getKey()).size(), lines.getOrDefault(e.getKey(), 0), money(e.getValue())));
                    total = total.add(e.getValue());
                }
                totals.add("Total available stock value: GHS " + money(total));
            }
            case MOVEMENTS -> {
                columns = List.of("Date", "Reference", "Type", "Store", "SKU", "Item", "State", "Quantity", "Before", "After",
                        "Unit", "Department", "By", "Reason");
                stock.allMovements(access, new MovementFilter(f.branchId(), f.storeId(), f.itemId(), f.movementType(), f.departmentId(),
                        from.atStartOfDay(zone).toInstant(), to.plusDays(1).atStartOfDay(zone).toInstant(), null)).forEach(m ->
                        rows.add(List.of(time(m.createdAt(), zone), nz(m.referenceNo()), label(m.type()), m.storeName(), m.sku(),
                                m.itemName(), label(m.state()), m.quantity(), m.previousBalance(), m.resultingBalance(), m.unitCode(),
                                nz(m.departmentName()), nz(m.actorName()), nz(m.reason()))));
                totals.add("Movements: " + rows.size());
            }
            case REQUISITIONS -> {
                columns = List.of("Number", "Raised", "Status", "Store", "Department", "Requested by", "Required by", "Lines",
                        "Returnables", "Purpose");
                List<RequisitionSummary> list = requisitions.summaries(requisitions.filtered(access, new RequisitionService.ListFilter(
                        null, null, f.storeId(), f.departmentId(), f.branchId(), null, from, to)));
                list.forEach(r -> rows.add(List.of(r.number(), time(r.createdAt(), zone), label(r.status()), r.storeName(),
                        nz(r.departmentName()), nz(r.requestedByName()), r.requiredDate() == null ? "" : r.requiredDate().toString(),
                        r.lineCount(), r.hasReturnables() ? "Yes" : "No", nz(r.purpose()))));
                totals.add("Requisitions: " + rows.size());
            }
            case ISSUES -> {
                columns = List.of("Waybill", "Issued", "Status", "Requisition", "Store", "Department", "Issued by", "Recipient",
                        "Signed", "Lines", "Returnable lines", "Outstanding qty", "Prints");
                waybills.all(access, new WaybillService.ListFilter(null, f.storeId(), f.departmentId(), f.branchId(), null, from, to,
                        false, false)).forEach(w -> rows.add(List.of(w.number(), time(w.issuedAt(), zone), label(w.status()),
                        nz(w.requisitionNo()), w.storeName(), nz(w.departmentName()), nz(w.issuedByName()), nz(w.recipientName()),
                        w.acknowledgedAt() == null ? "" : time(w.acknowledgedAt(), zone), w.lineCount(), w.returnableLines(),
                        w.outstandingQty(), w.printCount())));
                totals.add("Waybills: " + rows.size());
            }
            case OUTSTANDING_RETURNABLES, OVERDUE_RETURNABLES -> {
                columns = List.of("Waybill", "Issued", "Recipient", "Department", "Store", "SKU", "Item", "Issued qty", "Returned",
                        "Written off", "Outstanding", "Unit", "Due", "Days overdue", "Value (GHS)");
                BigDecimal value = BigDecimal.ZERO;
                for (var o : returns.allObligations(access, new ObligationFilter(type == ReportType.OVERDUE_RETURNABLES ? "overdue" : "open",
                        f.branchId(), f.storeId(), f.departmentId(), null, null, null, null, null, false))) {
                    rows.add(List.of(nz(o.waybillNo()), o.issuedAt() == null ? "" : time(o.issuedAt(), zone), nz(o.recipientName()),
                            nz(o.departmentName()), o.storeName(), o.sku(), o.itemName(), o.qtyIssued(), o.qtyReturned(),
                            o.qtyWrittenOff(), o.qtyOutstanding(), o.unitCode(), o.expectedReturnDate().toString(), o.daysOverdue(),
                            num(o.outstandingValue())));
                    if (o.outstandingValue() != null) value = value.add(o.outstandingValue());
                }
                totals.add("Lines: " + rows.size());
                totals.add("Outstanding value: GHS " + money(value));
            }
            case RETURNS -> {
                columns = List.of("Return", "Received", "Store", "Returned by", "Received by", "Waybill", "SKU", "Item", "Quantity",
                        "Unit", "Condition", "Notes");
                returns.allReturns(access, new ReturnService.ReturnFilter(f.branchId(), f.storeId(), f.departmentId(), from, to, null))
                        .forEach(r -> r.lines().forEach(l -> rows.add(List.of(r.number(), time(r.receivedAt(), zone), r.storeName(),
                                nz(r.returnedByName()), nz(r.receivedByName()), nz(l.waybillNo()), l.sku(), l.itemName(), l.quantity(),
                                l.unitCode(), label(l.condition()), nz(l.notes())))));
                totals.add("Lines: " + rows.size());
            }
            case WRITE_OFFS -> {
                columns = List.of("Number", "Reported", "Status", "Kind", "Source", "Store", "SKU", "Item", "Quantity", "Unit",
                        "Value (GHS)", "Responsible", "Reported by", "Decided by", "Decided", "Reason");
                BigDecimal value = BigDecimal.ZERO;
                for (var w : writeOffs.all(access, new WriteOffService.WriteOffFilter(null, f.branchId(), f.storeId(), from, to))) {
                    String responsible = String.join(" / ", java.util.stream.Stream.of(w.responsibleDepartmentName(), w.responsibleUserName())
                            .filter(Objects::nonNull).toList());
                    rows.add(List.of(w.number(), time(w.requestedAt(), zone), label(w.status()), label(w.kind()), label(w.source()),
                            w.storeName(), w.sku(), w.itemName(), w.quantity(), w.unitCode(), num(w.value()), responsible,
                            nz(w.requestedByName()), nz(w.decidedByName()), w.decidedAt() == null ? "" : time(w.decidedAt(), zone),
                            w.reason()));
                    if (w.value() != null && w.status() == com.restaurantmanager.core.store.returns.WriteOffStatus.APPROVED) {
                        value = value.add(w.value());
                    }
                }
                totals.add("Write-offs: " + rows.size());
                totals.add("Approved value: GHS " + money(value));
            }
            case RECEIPTS -> {
                columns = List.of("GRN", "Received", "Status", "Supplier", "Invoice", "Delivery note", "Store", "SKU", "Item", "Unit",
                        "Ordered", "Received qty", "Damaged", "Rejected", "Missing", "Accepted", "Unit cost (GHS)", "Value (GHS)",
                        "Batch", "Expiry", "Received by", "Confirmed by");
                BigDecimal value = BigDecimal.ZERO;
                for (var r : receipts.all(access, new GoodsReceiptService.ReceiptFilter(f.branchId(), f.storeId(), f.supplierId(), null,
                        from, to, null))) {
                    if (r.status().equals("CANCELLED")) continue;
                    for (var l : r.lines()) {
                        if (f.itemId() != null && !f.itemId().equals(l.itemId())) continue;
                        rows.add(List.of(r.number(), r.receivedOn() == null ? "" : r.receivedOn().toString(), r.status(), r.supplier(),
                                nz(r.invoiceNo()), nz(r.deliveryNoteNo()), r.storeName(), nz(l.sku()), nz(l.itemName()), nz(l.unitCode()),
                                num(l.quantityOrdered()), num(l.quantityReceived()), l.quantityDamaged(), l.quantityRejected(),
                                l.quantityMissing(), l.quantity(), num(l.unitCost()), money(l.lineValue()), nz(l.batchNo()),
                                l.expiryDate() == null ? "" : l.expiryDate().toString(), nz(r.receivedByName()), nz(r.confirmedByName())));
                        if (r.status().equals("CONFIRMED")) value = value.add(l.lineValue());
                    }
                }
                totals.add("Lines: " + rows.size());
                totals.add("Confirmed value: GHS " + money(value));
            }
            case SUPPLIERS -> {
                columns = List.of("Supplier", "Deliveries", "Drafts", "With discrepancies", "Lines", "Value (GHS)", "First", "Last");
                java.util.Map<String, Object[]> bySupplier = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                for (var r : receipts.all(access, new GoodsReceiptService.ReceiptFilter(f.branchId(), f.storeId(), f.supplierId(), null,
                        from, to, null))) {
                    if (r.status().equals("CANCELLED")) continue;
                    Object[] t = bySupplier.computeIfAbsent(r.supplier(), k -> new Object[]{0, 0, 0, 0, BigDecimal.ZERO, null, null});
                    boolean confirmed = r.status().equals("CONFIRMED");
                    if (confirmed) {
                        t[0] = (int) t[0] + 1;
                        t[3] = (int) t[3] + r.lines().size();
                        t[4] = ((BigDecimal) t[4]).add(r.totalValue());
                    } else {
                        t[1] = (int) t[1] + 1;
                    }
                    if (r.discrepancies()) t[2] = (int) t[2] + 1;
                    LocalDate day = r.receivedOn();
                    if (day != null && (t[5] == null || day.isBefore((LocalDate) t[5]))) t[5] = day;
                    if (day != null && (t[6] == null || day.isAfter((LocalDate) t[6]))) t[6] = day;
                }
                BigDecimal value = BigDecimal.ZERO;
                for (var e : bySupplier.entrySet()) {
                    Object[] t = e.getValue();
                    rows.add(List.of(e.getKey(), t[0], t[1], t[2], t[3], money((BigDecimal) t[4]),
                            t[5] == null ? "" : t[5].toString(), t[6] == null ? "" : t[6].toString()));
                    value = value.add((BigDecimal) t[4]);
                }
                totals.add("Suppliers: " + rows.size());
                totals.add("Confirmed value: GHS " + money(value));
            }
            case ISSUED_BY_DEPARTMENT -> {
                columns = List.of("Department", "SKU", "Item", "Unit", "Quantity issued", "Value (GHS)", "Issues");
                java.util.Map<String, Object[]> grouped = new java.util.TreeMap<>();
                stock.allMovements(access, new MovementFilter(f.branchId(), f.storeId(), f.itemId(), MovementType.STOCK_ISSUED,
                        f.departmentId(), from.atStartOfDay(zone).toInstant(), to.plusDays(1).atStartOfDay(zone).toInstant(), null))
                        .stream().filter(m -> m.quantity().signum() < 0)
                        .forEach(m -> {
                            Object[] t = grouped.computeIfAbsent(nz(m.departmentName()) + "|" + m.sku(),
                                    k -> new Object[]{nz(m.departmentName()), m.sku(), m.itemName(), m.unitCode(), BigDecimal.ZERO, BigDecimal.ZERO, 0});
                            BigDecimal q = m.quantity().negate();
                            t[4] = ((BigDecimal) t[4]).add(q);
                            if (m.unitCost() != null) t[5] = ((BigDecimal) t[5]).add(q.multiply(m.unitCost()));
                            t[6] = (int) t[6] + 1;
                        });
                BigDecimal value = BigDecimal.ZERO;
                for (Object[] t : grouped.values()) {
                    rows.add(List.of(t[0], t[1], t[2], t[3], t[4], money((BigDecimal) t[5]), t[6]));
                    value = value.add((BigDecimal) t[5]);
                }
                totals.add("Lines: " + rows.size());
                totals.add("Value issued at cost: GHS " + money(value));
            }
            case ADJUSTMENTS -> {
                columns = List.of("Date", "Reference", "Type", "Store", "SKU", "Item", "Quantity", "Before", "After", "Unit", "By", "Reason");
                for (MovementType t : List.of(MovementType.STOCK_ADJUSTMENT, MovementType.WASTAGE, MovementType.OPENING_BALANCE,
                        MovementType.QUARANTINE_RELEASE)) {
                    if (f.movementType() != null && f.movementType() != t) continue;
                    stock.allMovements(access, new MovementFilter(f.branchId(), f.storeId(), f.itemId(), t, null,
                            from.atStartOfDay(zone).toInstant(), to.plusDays(1).atStartOfDay(zone).toInstant(), null)).forEach(m ->
                            rows.add(List.of(time(m.createdAt(), zone), nz(m.referenceNo()), label(m.type()), m.storeName(), m.sku(),
                                    m.itemName(), m.quantity(), m.previousBalance(), m.resultingBalance(), m.unitCode(), nz(m.actorName()),
                                    nz(m.reason()))));
                }
                rows.sort((a, b) -> String.valueOf(b.get(0)).compareTo(String.valueOf(a.get(0))));
                totals.add("Adjustments: " + rows.size());
            }
            case DAMAGED_EXPIRED -> {
                columns = List.of("Date", "Source", "Reference", "Store", "SKU", "Item", "Quantity", "Unit", "Kind", "Status", "Value (GHS)", "Notes");
                for (var w : writeOffs.all(access, new WriteOffService.WriteOffFilter(null, f.branchId(), f.storeId(), from, to))) {
                    if (w.kind() != com.restaurantmanager.core.store.returns.WriteOffKind.DAMAGED
                            && w.kind() != com.restaurantmanager.core.store.returns.WriteOffKind.UNUSABLE
                            && w.kind() != com.restaurantmanager.core.store.returns.WriteOffKind.EXPIRED) continue;
                    if (f.itemId() != null && !f.itemId().equals(w.itemId())) continue;
                    rows.add(List.of(time(w.requestedAt(), zone), "Write-off", w.number(), w.storeName(), w.sku(), w.itemName(), w.quantity(),
                            w.unitCode(), label(w.kind()), label(w.status()), num(w.value()), nz(w.reason())));
                }
                for (var r : returns.allReturns(access, new ReturnService.ReturnFilter(f.branchId(), f.storeId(), f.departmentId(), from, to, null))) {
                    for (var l : r.lines()) {
                        if (l.condition().usable()) continue;
                        if (f.itemId() != null && !f.itemId().equals(l.itemId())) continue;
                        rows.add(List.of(time(r.receivedAt(), zone), "Return", r.number(), r.storeName(), l.sku(), l.itemName(), l.quantity(),
                                l.unitCode(), label(l.condition()), "Quarantined", "", nz(l.notes())));
                    }
                }
                for (var r : receipts.all(access, new GoodsReceiptService.ReceiptFilter(f.branchId(), f.storeId(), f.supplierId(),
                        com.restaurantmanager.core.store.receiving.ReceiptStatus.CONFIRMED, from, to, null))) {
                    for (var l : r.lines()) {
                        if (l.quantityDamaged().signum() == 0) continue;
                        if (f.itemId() != null && !f.itemId().equals(l.itemId())) continue;
                        rows.add(List.of(r.receivedOn() == null ? "" : r.receivedOn().toString(), "Delivery (refused)", r.number(), r.storeName(),
                                nz(l.sku()), nz(l.itemName()), l.quantityDamaged(), nz(l.unitCode()), "Damaged on arrival", "Not accepted",
                                "", r.supplier() + (l.remarks() == null ? "" : ": " + l.remarks())));
                    }
                }
                totals.add("Lines: " + rows.size());
            }
            case OUTSTANDING_WAYBILLS -> {
                columns = List.of("Waybill", "Issued", "Requisition", "Store", "Department", "Issued by", "Recipient", "Paper status", "Days open");
                LocalDate today = requisitions.today();
                for (var status : List.of(com.restaurantmanager.core.store.waybill.WaybillDocumentStatus.AWAITING_SIGNED_COPY,
                        com.restaurantmanager.core.store.waybill.WaybillDocumentStatus.SIGNED_COPY_UPLOADED)) {
                    waybills.all(access, new WaybillService.ListFilter(null, f.storeId(), f.departmentId(), f.branchId(), null, null, null,
                            false, false, status)).stream().filter(w -> w.status() != com.restaurantmanager.core.store.waybill.WaybillStatus.REVERSED)
                            .forEach(w -> rows.add(List.of(w.number(), time(w.issuedAt(), zone), nz(w.requisitionNo()), w.storeName(),
                                    nz(w.departmentName()), nz(w.issuedByName()), nz(w.recipientName()), label(w.documentStatus()),
                                    java.time.temporal.ChronoUnit.DAYS.between(w.issuedAt().atZone(zone).toLocalDate(), today))));
                }
                totals.add("Waybills: " + rows.size());
            }
            default -> throw new ApiException(400, "Unknown report");
        }
        return new Table(type.title, subtitle, columns, rows, totals);
    }

    @Transactional(readOnly = true)
    public ReportFile export(StoreAccess access, ReportType type, Format format, Filter f) {
        Table table = build(access, type, f);
        String base = "store-" + type.name().toLowerCase().replace('_', '-') + "-" + requisitions.today();
        return switch (format) {
            case CSV -> new ReportFile(base + ".csv", "text/csv", csv(table));
            case XLSX -> new ReportFile(base + ".xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    XlsxWriter.write(type.title, table.columns(), table.rows()));
            case PDF -> new ReportFile(base + ".pdf", "application/pdf", pdf(table));
        };
    }

    static byte[] csv(Table table) {
        StringBuilder sb = new StringBuilder("﻿");
        sb.append(String.join(",", table.columns().stream().map(StoreReportService::csvCell).toList())).append("\r\n");
        for (List<Object> row : table.rows()) {
            sb.append(String.join(",", row.stream().map(v -> csvCell(v instanceof BigDecimal d ? d.stripTrailingZeros().toPlainString()
                    : v == null ? "" : v.toString())).toList())).append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Quotes when needed, and defuses cells that a spreadsheet would run as a formula. */
    static String csvCell(String value) {
        String v = value == null ? "" : value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0 && !v.matches("-?\\d+(\\.\\d+)?")) {
            v = "'" + v;
        }
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private static byte[] pdf(Table table) {
        PdfTableDocument doc = new PdfTableDocument("KENVO - " + table.title(), table.columns().size() > 7);
        table.subtitle().forEach(doc::subtitle);
        for (String t : table.totals()) {
            int i = t.indexOf(": ");
            doc.summary(i > 0 ? t.substring(0, i) : t, i > 0 ? t.substring(i + 2) : "");
        }
        double[] widths = new double[table.columns().size()];
        Arrays.fill(widths, 1);
        doc.columns(table.columns().toArray(String[]::new), widths);
        for (List<Object> row : table.rows()) {
            doc.row(row.stream().map(v -> v instanceof BigDecimal d ? d.stripTrailingZeros().toPlainString() : v).toList());
        }
        return doc.toBytes();
    }

    private static String time(Instant i, ZoneId zone) {
        return i == null ? "" : DATE_TIME.format(i.atZone(zone));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static Object num(BigDecimal v) {
        return v == null ? "" : v.setScale(2, RoundingMode.HALF_UP);
    }

    private static String money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String label(Enum<?> e) {
        return e == null ? "" : RequisitionService.label(e);
    }
}
