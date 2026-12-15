package com.restaurantmanager.core.store;

import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.returns.ReturnService;
import com.restaurantmanager.core.store.returns.ReturnService.ObligationFilter;
import com.restaurantmanager.core.store.returns.ReturnService.ObligationView;
import com.restaurantmanager.core.store.returns.ReturnService.ReturnFilter;
import com.restaurantmanager.core.store.returns.ReturnService.ReturnRequest;
import com.restaurantmanager.core.store.returns.ReturnService.ReturnView;
import com.restaurantmanager.core.store.returns.WriteOffService;
import com.restaurantmanager.core.store.returns.WriteOffService.DecisionRequest;
import com.restaurantmanager.core.store.returns.WriteOffService.WriteOffFilter;
import com.restaurantmanager.core.store.returns.WriteOffService.WriteOffRequest;
import com.restaurantmanager.core.store.returns.WriteOffService.WriteOffView;
import com.restaurantmanager.core.store.returns.WriteOffStatus;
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

/** Returnable items out on loan, returns received, and write-offs of missing or damaged stock. */
@RestController
@RequestMapping("/store")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','CHEF','STORE')")
public class StoreReturnController {
    private final StoreAccessService accessService;
    private final ReturnService returns;
    private final WriteOffService writeOffs;

    public StoreReturnController(StoreAccessService accessService, ReturnService returns, WriteOffService writeOffs) {
        this.accessService = accessService;
        this.returns = returns;
        this.writeOffs = writeOffs;
    }

    /** {@code state}: open (default), overdue, closed or all. */
    @GetMapping("/obligations")
    public PageResult<ObligationView> obligations(@RequestParam(required = false) String state,
                                                  @RequestParam(required = false) UUID branchId,
                                                  @RequestParam(required = false) UUID storeId,
                                                  @RequestParam(required = false) UUID departmentId,
                                                  @RequestParam(required = false) UUID recipientId,
                                                  @RequestParam(required = false) UUID waybillId,
                                                  @RequestParam(required = false) String q,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueFrom,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueTo,
                                                  @RequestParam(defaultValue = "false") boolean mine,
                                                  @RequestParam(required = false) Integer page,
                                                  @RequestParam(required = false) Integer size,
                                                  @AuthenticationPrincipal UserPrincipal principal) {
        return returns.obligations(accessService.access(principal), new ObligationFilter(state, branchId, storeId, departmentId,
                recipientId, waybillId, q, dueFrom, dueTo, mine), page, size);
    }

    @GetMapping("/returns")
    public PageResult<ReturnView> returns(@RequestParam(required = false) UUID branchId,
                                          @RequestParam(required = false) UUID storeId,
                                          @RequestParam(required = false) UUID departmentId,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                          @RequestParam(required = false) String q,
                                          @RequestParam(required = false) Integer page,
                                          @RequestParam(required = false) Integer size,
                                          @AuthenticationPrincipal UserPrincipal principal) {
        return returns.returns(accessService.access(principal), new ReturnFilter(branchId, storeId, departmentId, from, to, q), page, size);
    }

    /** Lines of a waybill issued for consumption, and how much of each may still be returned. */
    @GetMapping("/returns/issued/{waybillId}")
    public java.util.List<ReturnService.IssuedLine> issuedForConsumption(@PathVariable UUID waybillId,
                                                                         @AuthenticationPrincipal UserPrincipal principal) {
        return returns.issuedForConsumption(accessService.access(principal), waybillId);
    }

    @PostMapping("/returns")
    public ReturnView recordReturn(@Valid @RequestBody ReturnRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return returns.record(accessService.access(principal), request);
    }

    @GetMapping("/write-offs")
    public PageResult<WriteOffView> writeOffs(@RequestParam(required = false) WriteOffStatus status,
                                              @RequestParam(required = false) UUID branchId,
                                              @RequestParam(required = false) UUID storeId,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                              @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        return writeOffs.list(accessService.access(principal), new WriteOffFilter(status, branchId, storeId, from, to), page, size);
    }

    @PostMapping("/write-offs")
    public WriteOffView requestWriteOff(@Valid @RequestBody WriteOffRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return writeOffs.request(accessService.access(principal), request);
    }

    @PostMapping("/write-offs/{id}/approve")
    public WriteOffView approve(@PathVariable UUID id, @Valid @RequestBody DecisionRequest request,
                                @AuthenticationPrincipal UserPrincipal principal) {
        return writeOffs.approve(accessService.access(principal), id, request);
    }

    @PostMapping("/write-offs/{id}/reject")
    public WriteOffView reject(@PathVariable UUID id, @Valid @RequestBody DecisionRequest request,
                               @AuthenticationPrincipal UserPrincipal principal) {
        return writeOffs.reject(accessService.access(principal), id, request);
    }
}
