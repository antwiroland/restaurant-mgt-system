package com.restaurantmanager.core.store;

import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.requisition.RequisitionService;
import com.restaurantmanager.core.store.requisition.RequisitionService.ApprovalRequest;
import com.restaurantmanager.core.store.requisition.RequisitionService.DecisionRequest;
import com.restaurantmanager.core.store.requisition.RequisitionService.ListFilter;
import com.restaurantmanager.core.store.requisition.RequisitionService.RequisitionDetail;
import com.restaurantmanager.core.store.requisition.RequisitionService.RequisitionRequest;
import com.restaurantmanager.core.store.requisition.RequisitionService.RequisitionSummary;
import com.restaurantmanager.core.store.requisition.RequisitionStatus;
import com.restaurantmanager.core.store.waybill.IssueService;
import com.restaurantmanager.core.store.waybill.IssueService.IssueRequest;
import com.restaurantmanager.core.store.waybill.WaybillService;
import com.restaurantmanager.core.store.waybill.WaybillService.WaybillDocument;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/** Requisitions through their workflow, and issuing stock against them. */
@RestController
@RequestMapping("/store/requisitions")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','CHEF','STORE')")
public class StoreRequisitionController {
    private final StoreAccessService accessService;
    private final RequisitionService requisitions;
    private final IssueService issues;
    private final WaybillService waybills;

    public StoreRequisitionController(StoreAccessService accessService, RequisitionService requisitions, IssueService issues,
                                      WaybillService waybills) {
        this.accessService = accessService;
        this.requisitions = requisitions;
        this.issues = issues;
        this.waybills = waybills;
    }

    @GetMapping
    public PageResult<RequisitionSummary> list(@RequestParam(required = false) RequisitionStatus status,
                                               @RequestParam(required = false) String scope,
                                               @RequestParam(required = false) UUID storeId,
                                               @RequestParam(required = false) UUID departmentId,
                                               @RequestParam(required = false) UUID branchId,
                                               @RequestParam(required = false) String q,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                               @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size,
                                               @AuthenticationPrincipal UserPrincipal principal) {
        return requisitions.list(accessService.access(principal),
                new ListFilter(status, scope, storeId, departmentId, branchId, q, from, to), page, size);
    }

    @GetMapping("/{id}")
    public RequisitionDetail detail(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return requisitions.detail(accessService.access(principal), id);
    }

    @PostMapping
    public RequisitionDetail create(@Valid @RequestBody RequisitionRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return requisitions.create(accessService.access(principal), request);
    }

    @PutMapping("/{id}")
    public RequisitionDetail update(@PathVariable UUID id, @Valid @RequestBody RequisitionRequest request,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        return requisitions.update(accessService.access(principal), id, request);
    }

    @PostMapping("/{id}/submit")
    public RequisitionDetail submit(@PathVariable UUID id, @Valid @RequestBody(required = false) DecisionRequest request,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        return requisitions.submit(accessService.access(principal), id, request == null ? null : request.version());
    }

    @PostMapping("/{id}/endorse")
    public RequisitionDetail endorse(@PathVariable UUID id, @Valid @RequestBody DecisionRequest request,
                                     @AuthenticationPrincipal UserPrincipal principal) {
        return requisitions.endorse(accessService.access(principal), id, request);
    }

    @PostMapping("/{id}/approve")
    public RequisitionDetail approve(@PathVariable UUID id, @Valid @RequestBody ApprovalRequest request,
                                     @AuthenticationPrincipal UserPrincipal principal) {
        return requisitions.approve(accessService.access(principal), id, request);
    }

    @PostMapping("/{id}/reject")
    public RequisitionDetail reject(@PathVariable UUID id, @Valid @RequestBody DecisionRequest request,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        return requisitions.reject(accessService.access(principal), id, request);
    }

    @PostMapping("/{id}/cancel")
    public RequisitionDetail cancel(@PathVariable UUID id, @Valid @RequestBody DecisionRequest request,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        return requisitions.cancel(accessService.access(principal), id, request);
    }

    @PostMapping("/{id}/close-remaining")
    public RequisitionDetail closeRemaining(@PathVariable UUID id, @Valid @RequestBody DecisionRequest request,
                                            @AuthenticationPrincipal UserPrincipal principal) {
        return requisitions.closeRemaining(accessService.access(principal), id, request);
    }

    /** Issues stock against an approved requisition and returns the generated waybill. */
    @PostMapping("/{id}/issue")
    public WaybillDocument issue(@PathVariable UUID id, @Valid @RequestBody IssueRequest request,
                                 @AuthenticationPrincipal UserPrincipal principal) {
        StoreAccess access = accessService.access(principal);
        UUID waybillId = issues.issue(access, id, request);
        return waybills.document(access, waybillId);
    }
}
