package com.restaurantmanager.core.store;

import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.waybill.WaybillService;
import com.restaurantmanager.core.store.waybill.WaybillService.AcknowledgeRequest;
import com.restaurantmanager.core.store.waybill.WaybillService.ListFilter;
import com.restaurantmanager.core.store.waybill.WaybillService.ReverseRequest;
import com.restaurantmanager.core.store.waybill.WaybillService.WaybillDocument;
import com.restaurantmanager.core.store.waybill.WaybillService.WaybillSummary;
import com.restaurantmanager.core.store.waybill.WaybillStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/** Waybills: list, the printable document, the recipient's signature, print logging, PDF and reversal. */
@RestController
@RequestMapping("/store/waybills")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','CHEF')")
public class StoreWaybillController {
    private final StoreAccessService accessService;
    private final WaybillService waybills;

    public StoreWaybillController(StoreAccessService accessService, WaybillService waybills) {
        this.accessService = accessService;
        this.waybills = waybills;
    }

    @GetMapping
    public PageResult<WaybillSummary> list(@RequestParam(required = false) WaybillStatus status,
                                           @RequestParam(required = false) UUID storeId,
                                           @RequestParam(required = false) UUID departmentId,
                                           @RequestParam(required = false) UUID branchId,
                                           @RequestParam(required = false) String q,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                           @RequestParam(defaultValue = "false") boolean mine,
                                           @RequestParam(defaultValue = "false") boolean returnablesOnly,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size,
                                           @AuthenticationPrincipal UserPrincipal principal) {
        return waybills.list(accessService.access(principal),
                new ListFilter(status, storeId, departmentId, branchId, q, from, to, mine, returnablesOnly), page, size);
    }

    @GetMapping("/{id}")
    public WaybillDocument document(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return waybills.document(accessService.access(principal), id);
    }

    @PostMapping("/{id}/acknowledge")
    public WaybillDocument acknowledge(@PathVariable UUID id, @Valid @RequestBody AcknowledgeRequest request,
                                       @AuthenticationPrincipal UserPrincipal principal, HttpServletRequest http) {
        return waybills.acknowledge(accessService.access(principal), id, request, http.getRemoteAddr(), http.getHeader("User-Agent"));
    }

    /** Called by the print view before the browser prints; adds a copy number and an audit entry. No stock moves. */
    @PostMapping("/{id}/print")
    public WaybillDocument print(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return waybills.recordPrint(accessService.access(principal), id, "print");
    }

    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        WaybillService.PdfFile file = waybills.pdf(accessService.access(principal), id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.filename()).build().toString())
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PDF)
                .body(file.content());
    }

    @GetMapping("/{id}/signature")
    public ResponseEntity<byte[]> signature(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.IMAGE_PNG)
                .body(waybills.signature(accessService.access(principal), id));
    }

    @PostMapping("/{id}/reverse")
    public WaybillDocument reverse(@PathVariable UUID id, @Valid @RequestBody ReverseRequest request,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return waybills.reverse(accessService.access(principal), id, request);
    }
}
