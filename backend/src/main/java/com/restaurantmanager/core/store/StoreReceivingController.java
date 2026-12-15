package com.restaurantmanager.core.store;

import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.document.StoreDocumentEntity.Kind;
import com.restaurantmanager.core.store.document.StoreDocumentService;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService.CancelRequest;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService.ReceiptFilter;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService.ReceiptRequest;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService.ReceiptView;
import com.restaurantmanager.core.store.receiving.ReceiptStatus;
import com.restaurantmanager.core.store.supplier.SupplierService;
import com.restaurantmanager.core.store.supplier.SupplierService.StatusRequest;
import com.restaurantmanager.core.store.supplier.SupplierService.SupplierDetail;
import com.restaurantmanager.core.store.supplier.SupplierService.SupplierRequest;
import com.restaurantmanager.core.store.supplier.SupplierService.SupplierView;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.UUID;

/** Supplier deliveries (goods received notes) and the suppliers themselves. Permissions are checked in the services. */
@RestController
@RequestMapping("/store")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','CHEF','STORE')")
public class StoreReceivingController {
    private final StoreAccessService accessService;
    private final GoodsReceiptService receipts;
    private final SupplierService suppliers;

    public StoreReceivingController(StoreAccessService accessService, GoodsReceiptService receipts, SupplierService suppliers) {
        this.accessService = accessService;
        this.receipts = receipts;
        this.suppliers = suppliers;
    }

    // ---- goods received notes

    @GetMapping("/receipts")
    public PageResult<ReceiptView> list(@RequestParam(required = false) UUID branchId,
                                        @RequestParam(required = false) UUID storeId,
                                        @RequestParam(required = false) UUID supplierId,
                                        @RequestParam(required = false) ReceiptStatus status,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                        @RequestParam(required = false) String q,
                                        @RequestParam(required = false) Integer page,
                                        @RequestParam(required = false) Integer size,
                                        @AuthenticationPrincipal UserPrincipal principal) {
        return receipts.list(accessService.access(principal), new ReceiptFilter(branchId, storeId, supplierId, status, from, to, q), page, size);
    }

    @GetMapping("/receipts/{id}")
    public ReceiptView get(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return receipts.get(accessService.access(principal), id);
    }

    /** Records a delivery (confirmed at once unless {@code draft} is true). Same {@code requestKey} twice records it once. */
    @PostMapping("/receipts")
    public ReceiptView receive(@Valid @RequestBody ReceiptRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return receipts.receive(accessService.access(principal), request);
    }

    @PutMapping("/receipts/{id}")
    public ReceiptView update(@PathVariable UUID id, @Valid @RequestBody ReceiptRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return receipts.update(accessService.access(principal), id, request);
    }

    @PostMapping("/receipts/{id}/confirm")
    public ReceiptView confirm(@PathVariable UUID id, @RequestParam(required = false) Long version,
                               @AuthenticationPrincipal UserPrincipal principal) {
        return receipts.confirm(accessService.access(principal), id, version);
    }

    @PostMapping("/receipts/{id}/cancel")
    public ReceiptView cancel(@PathVariable UUID id, @Valid @RequestBody CancelRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return receipts.cancel(accessService.access(principal), id, request);
    }

    @PostMapping(value = "/receipts/{id}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ReceiptView attach(@PathVariable UUID id, @RequestParam Kind kind, @RequestPart("file") MultipartFile file,
                              @AuthenticationPrincipal UserPrincipal principal) throws IOException {
        return receipts.attach(accessService.access(principal), id, kind, file.getBytes(), file.getOriginalFilename());
    }

    @GetMapping("/receipts/{id}/documents/{documentId}")
    public ResponseEntity<byte[]> document(@PathVariable UUID id, @PathVariable UUID documentId,
                                           @RequestParam(defaultValue = "false") boolean inline,
                                           @AuthenticationPrincipal UserPrincipal principal) {
        return file(receipts.document(accessService.access(principal), id, documentId), inline);
    }

    @GetMapping("/receipts/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        byte[] pdf = receipts.pdf(accessService.access(principal), id);
        return file(new StoreDocumentService.Download("goods-received-note.pdf", MediaType.APPLICATION_PDF_VALUE, pdf), true);
    }

    // ---- suppliers

    @GetMapping("/suppliers")
    public PageResult<SupplierView> suppliers(@RequestParam(required = false) String q, @RequestParam(required = false) Boolean active,
                                              @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        return suppliers.list(accessService.access(principal), q, active, page, size);
    }

    @GetMapping("/suppliers/{id}")
    public SupplierDetail supplier(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return suppliers.detail(accessService.access(principal), id);
    }

    @PostMapping("/suppliers")
    public SupplierView createSupplier(@Valid @RequestBody SupplierRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return suppliers.create(accessService.access(principal), request);
    }

    @PutMapping("/suppliers/{id}")
    public SupplierView updateSupplier(@PathVariable UUID id, @Valid @RequestBody SupplierRequest request,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        return suppliers.update(accessService.access(principal), id, request);
    }

    @PostMapping("/suppliers/{id}/activate")
    public SupplierView activate(@PathVariable UUID id, @Valid @RequestBody StatusRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return suppliers.setActive(accessService.access(principal), id, true, request.version(), request.reason());
    }

    @PostMapping("/suppliers/{id}/deactivate")
    public SupplierView deactivate(@PathVariable UUID id, @Valid @RequestBody StatusRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return suppliers.setActive(accessService.access(principal), id, false, request.version(), request.reason());
    }

    static ResponseEntity<byte[]> file(StoreDocumentService.Download download, boolean inline) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(download.contentType()));
        headers.setContentDisposition((inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(download.fileName()).build());
        headers.set("X-Content-Type-Options", "nosniff");
        headers.setCacheControl("private, no-store");
        return new ResponseEntity<>(download.content(), headers, HttpStatus.OK);
    }
}
