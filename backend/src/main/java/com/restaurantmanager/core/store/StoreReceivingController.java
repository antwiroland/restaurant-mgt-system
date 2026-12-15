package com.restaurantmanager.core.store;

import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService.ReceiptFilter;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService.ReceiptRequest;
import com.restaurantmanager.core.store.receiving.GoodsReceiptService.ReceiptView;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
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

/** Goods received notes: deliveries from suppliers into a store. */
@RestController
@RequestMapping("/store/receipts")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','CHEF')")
public class StoreReceivingController {
    private final StoreAccessService accessService;
    private final GoodsReceiptService receipts;

    public StoreReceivingController(StoreAccessService accessService, GoodsReceiptService receipts) {
        this.accessService = accessService;
        this.receipts = receipts;
    }

    @GetMapping
    public PageResult<ReceiptView> list(@RequestParam(required = false) UUID branchId,
                                        @RequestParam(required = false) UUID storeId,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                        @RequestParam(required = false) String q,
                                        @RequestParam(required = false) Integer page,
                                        @RequestParam(required = false) Integer size,
                                        @AuthenticationPrincipal UserPrincipal principal) {
        return receipts.list(accessService.access(principal), new ReceiptFilter(branchId, storeId, from, to, q), page, size);
    }

    @GetMapping("/{id}")
    public ReceiptView get(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return receipts.get(accessService.access(principal), id);
    }

    /** Same {@code requestKey} twice records the delivery once. */
    @PostMapping
    public ReceiptView receive(@Valid @RequestBody ReceiptRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return receipts.receive(accessService.access(principal), request);
    }
}
