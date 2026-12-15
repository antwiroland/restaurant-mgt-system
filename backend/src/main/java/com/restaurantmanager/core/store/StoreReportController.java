package com.restaurantmanager.core.store;

import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.ledger.MovementType;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.report.StoreDashboardService;
import com.restaurantmanager.core.store.report.StoreDashboardService.Dashboard;
import com.restaurantmanager.core.store.report.StoreReportService;
import com.restaurantmanager.core.store.report.StoreReportService.Filter;
import com.restaurantmanager.core.store.report.StoreReportService.Format;
import com.restaurantmanager.core.store.report.StoreReportService.ReportFile;
import com.restaurantmanager.core.store.report.StoreReportService.ReportInfo;
import com.restaurantmanager.core.store.report.StoreReportService.ReportType;
import com.restaurantmanager.core.store.report.StoreReportService.Table;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/store")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','CHEF','STORE')")
public class StoreReportController {
    private final StoreAccessService accessService;
    private final StoreDashboardService dashboard;
    private final StoreReportService reports;

    public StoreReportController(StoreAccessService accessService, StoreDashboardService dashboard, StoreReportService reports) {
        this.accessService = accessService;
        this.dashboard = dashboard;
        this.reports = reports;
    }

    @GetMapping("/dashboard")
    public Dashboard dashboard(@RequestParam(required = false) UUID branchId,
                               @RequestParam(required = false) UUID storeId,
                               @RequestParam(required = false) UUID departmentId,
                               @RequestParam(required = false) UUID categoryId,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                               @AuthenticationPrincipal UserPrincipal principal) {
        return dashboard.dashboard(accessService.requireAny(principal, StorePermission.VIEW, StorePermission.REPORTS_VIEW,
                StorePermission.AUDIT_VIEW), new StoreDashboardService.Filter(branchId, storeId, departmentId, categoryId, from, to));
    }

    @GetMapping("/reports")
    public List<ReportInfo> catalogue(@AuthenticationPrincipal UserPrincipal principal) {
        accessService.requireAny(principal, StorePermission.REPORTS_VIEW, StorePermission.AUDIT_VIEW);
        return reports.catalogue();
    }

    @GetMapping("/reports/{type}")
    public Table report(@PathVariable ReportType type,
                        @RequestParam(required = false) UUID branchId,
                        @RequestParam(required = false) UUID storeId,
                        @RequestParam(required = false) UUID departmentId,
                        @RequestParam(required = false) UUID categoryId,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                        @RequestParam(required = false) UUID supplierId,
                        @RequestParam(required = false) UUID itemId,
                        @RequestParam(required = false) MovementType movementType,
                        @AuthenticationPrincipal UserPrincipal principal) {
        return reports.build(accessService.access(principal), type,
                new Filter(branchId, storeId, departmentId, categoryId, from, to, supplierId, itemId, movementType));
    }

    @GetMapping("/reports/{type}/export")
    public ResponseEntity<byte[]> export(@PathVariable ReportType type,
                                         @RequestParam(defaultValue = "CSV") Format format,
                                         @RequestParam(required = false) UUID branchId,
                                         @RequestParam(required = false) UUID storeId,
                                         @RequestParam(required = false) UUID departmentId,
                                         @RequestParam(required = false) UUID categoryId,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(required = false) UUID supplierId,
                                         @RequestParam(required = false) UUID itemId,
                                         @RequestParam(required = false) MovementType movementType,
                                         @AuthenticationPrincipal UserPrincipal principal) {
        ReportFile file = reports.export(accessService.access(principal), type, format,
                new Filter(branchId, storeId, departmentId, categoryId, from, to, supplierId, itemId, movementType));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.filename()).build().toString())
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(file.contentType()))
                .body(file.content());
    }
}
