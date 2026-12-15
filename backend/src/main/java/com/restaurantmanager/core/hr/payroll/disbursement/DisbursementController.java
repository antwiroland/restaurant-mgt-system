package com.restaurantmanager.core.hr.payroll.disbursement;

import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/hr/payroll/payouts")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','HR','CHEF','STORE')")
public class DisbursementController {
    private final DisbursementService payouts;

    public DisbursementController(DisbursementService payouts) {
        this.payouts = payouts;
    }

    @GetMapping("/provider")
    public DisbursementService.ProviderInfo provider(@AuthenticationPrincipal UserPrincipal principal) {
        return payouts.providerInfo(principal);
    }

    @GetMapping("/banks")
    public List<PayoutProvider.Bank> banks(@RequestParam(required = false) String currency, @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.banks(principal, currency);
    }

    @GetMapping
    public List<DisbursementService.BatchSummary> list(@RequestParam(required = false) UUID runId, @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.list(principal, runId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DisbursementService.CreateResult create(@Valid @RequestBody DisbursementService.CreateRequest request,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.create(principal, request);
    }

    @GetMapping("/{id}")
    public DisbursementService.BatchDetail get(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.get(principal, id);
    }

    @DeleteMapping("/{id}/items/{itemId}")
    public DisbursementService.BatchDetail removeItem(@PathVariable UUID id, @PathVariable UUID itemId, @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.removeItem(principal, id, itemId);
    }

    @PostMapping("/{id}/submit")
    public DisbursementService.BatchDetail submit(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.submit(principal, id);
    }

    @PostMapping("/{id}/approve")
    public DisbursementService.BatchDetail approve(@PathVariable UUID id, @Valid @RequestBody DisbursementService.ApproveRequest request,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.approve(principal, id, request);
    }

    @PostMapping("/{id}/reject")
    public DisbursementService.BatchDetail reject(@PathVariable UUID id, @Valid @RequestBody DisbursementService.NoteRequest request,
                                                  @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.reject(principal, id, request);
    }

    @PostMapping("/{id}/cancel")
    public DisbursementService.BatchDetail cancel(@PathVariable UUID id, @Valid @RequestBody DisbursementService.NoteRequest request,
                                                  @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.cancel(principal, id, request);
    }

    @PostMapping("/{id}/send")
    public DisbursementService.BatchDetail send(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.send(principal, id);
    }

    @PostMapping("/items/{itemId}/check")
    public DisbursementService.ItemView check(@PathVariable UUID itemId, @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.check(principal, itemId);
    }

    @PostMapping("/items/{itemId}/retry")
    public DisbursementService.ItemView retry(@PathVariable UUID itemId, @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.retry(principal, itemId);
    }

    @PostMapping("/items/{itemId}/cancel")
    public DisbursementService.ItemView cancelItem(@PathVariable UUID itemId, @Valid @RequestBody DisbursementService.NoteRequest request,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        return payouts.cancelItem(principal, itemId, request);
    }
}
