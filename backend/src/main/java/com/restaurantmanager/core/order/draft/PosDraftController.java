package com.restaurantmanager.core.order.draft;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Parked POS tickets ("hold" and "resume"). */
@RestController
@RequestMapping("/pos/drafts")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
public class PosDraftController {
    private final PosDraftService service;

    public PosDraftController(PosDraftService service) {
        this.service = service;
    }

    public record CreateDraftRequest(@Size(max = 80) String label, @NotNull JsonNode payload) {
    }

    public record UpdateDraftRequest(@Size(max = 80) String label, @NotNull JsonNode payload, @NotNull Long version) {
    }

    @GetMapping
    public List<PosDraftService.DraftSummary> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.list(principal);
    }

    @GetMapping("/{id}")
    public PosDraftService.DraftResponse get(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.get(id, principal);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PosDraftService.DraftResponse create(@Valid @RequestBody CreateDraftRequest request,
                                                @AuthenticationPrincipal UserPrincipal principal) {
        return service.create(request.label(), request.payload(), principal);
    }

    @PutMapping("/{id}")
    public PosDraftService.DraftResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateDraftRequest request,
                                                @AuthenticationPrincipal UserPrincipal principal) {
        return service.update(id, request.label(), request.payload(), request.version(), principal);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        service.delete(id, principal);
    }
}
