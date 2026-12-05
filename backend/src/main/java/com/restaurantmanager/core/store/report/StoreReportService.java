package com.restaurantmanager.core.store.report;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.reporting.PdfTableDocument;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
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
        VALUATION("Stock valuation by category"),
        MOVEMENTS("Stock movement ledger"),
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

    public record Filter(UUID branchId, UUID storeId, UUID departmentId, UUID categoryId, LocalDate from, LocalDate to) {}

    public record Table(String title, List<String> subtitle, List<String> columns, List<List<Object>> rows,
                        List<String> totals) {}

    public record ReportFile(String filename, String contentType, byte[] content) {}

    public record ReportInfo(ReportType type, String title, boolean dated) {}

    private final StockQueryService stock;
    private final RequisitionService requisitions;
    private final WaybillService waybills;
    private final ReturnService returns;
    private final WriteOffService writeOffs;

    public StoreReportService(StockQueryService stock, RequisitionService requisitions, WaybillService waybills,
                              ReturnService returns, WriteOffService writeOffs) {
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
            case MOVEMENTS, REQUISITIONS, ISSUES, RETURNS, WRITE_OFFS -> true;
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
            case STOCK_BALANCE, LOW_STOCK, QUARANTINE -> {
                columns = List.of("Store", "SKU", "Item", "Category", "Unit", "Class", "Available", "Quarantine", "On loan",
                        "Unit cost (GHS)", "Value (GHS)", "Status");
                List<BalanceView> balances = stock.allBalances(access, new BalanceFilter(f.branchId(), f.storeId(), f.categoryId(),
                        null, null, type == ReportType.QUARANTINE));
                BigDecimal value = BigDecimal.ZERO;
                for (BalanceView b : balances) {
                    if (type == ReportType.LOW_STOCK && b.status() == StockStatus.OK) continue;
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
                stock.allMovements(access, new MovementFilter(f.branchId(), f.storeId(), null, null, f.departmentId(),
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
