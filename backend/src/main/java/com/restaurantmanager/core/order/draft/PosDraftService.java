package com.restaurantmanager.core.order.draft;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantmanager.core.cart.StoredJson;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Parked POS tickets, shared by the staff of a branch so a ticket started on one till can be finished on another.
 * Drafts never create orders, payments or stock movements: resuming one fills the ticket, and placing it goes
 * through the normal order flow (full re-pricing and stock checks).
 */
@Service
public class PosDraftService {
    static final int MAX_BYTES = 64 * 1024;
    static final int MAX_PER_BRANCH = 50;

    private final PosDraftRepository repository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    public PosDraftService(PosDraftRepository repository, UserRepository userRepository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    public record DraftSummary(UUID id, String label, int itemCount, long version, UUID createdBy, String createdByName,
                               Instant createdAt, Instant updatedAt) {
    }

    public record DraftResponse(UUID id, String label, JsonNode payload, int itemCount, long version, UUID createdBy,
                                String createdByName, Instant createdAt, Instant updatedAt) {
    }

    /** Drafts of the caller's branch (all branches for staff without one, e.g. a head-office admin). */
    @Transactional(readOnly = true)
    public List<DraftSummary> list(UserPrincipal principal) {
        List<PosDraftEntity> drafts = principal.branchId() != null
                ? repository.findByBranchIdOrderByUpdatedAtDesc(principal.branchId())
                : principal.role() == Role.ADMIN ? repository.findAllByOrderByUpdatedAtDesc()
                : repository.findByBranchIdIsNullOrderByUpdatedAtDesc();
        return drafts.stream()
                .map(d -> new DraftSummary(d.getId(), d.getLabel(), d.getItemCount(), d.getVersion(), d.getCreatedBy(),
                        name(d.getCreatedBy()), d.getCreatedAt(), d.getUpdatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public DraftResponse get(UUID id, UserPrincipal principal) {
        return toResponse(visible(repository.findById(id), principal));
    }

    @Transactional
    public DraftResponse create(String label, JsonNode payload, UserPrincipal principal) {
        String json = StoredJson.object(objectMapper, payload, MAX_BYTES);
        long existing = principal.branchId() == null ? repository.countByBranchIdIsNull() : repository.countByBranchId(principal.branchId());
        if (existing >= MAX_PER_BRANCH) {
            throw new ApiException(409, "There are already " + MAX_PER_BRANCH + " parked tickets. Finish or delete some first.");
        }
        PosDraftEntity draft = new PosDraftEntity();
        draft.setBranchId(principal.branchId());
        draft.setCreatedBy(principal.userId());
        draft.setLabel(label(label));
        draft.setPayload(json);
        draft.setItemCount(itemCount(payload));
        return toResponse(repository.saveAndFlush(draft));
    }

    /** Saves over a draft if {@code expectedVersion} is current; otherwise 409 (someone else changed it). */
    @Transactional
    public DraftResponse update(UUID id, String label, JsonNode payload, long expectedVersion, UserPrincipal principal) {
        PosDraftEntity draft = visible(repository.lockById(id), principal);
        if (draft.getVersion() != expectedVersion) {
            throw new ApiException(409, "This ticket was changed on another till. Reopen it to see the latest.");
        }
        draft.setPayload(StoredJson.object(objectMapper, payload, MAX_BYTES));
        draft.setItemCount(itemCount(payload));
        if (label != null && !label.isBlank()) {
            draft.setLabel(label(label));
        }
        draft.setUpdatedBy(principal.userId());
        draft.setVersion(draft.getVersion() + 1);
        draft.setUpdatedAt(Instant.now());
        return toResponse(repository.saveAndFlush(draft));
    }

    @Transactional
    public void delete(UUID id, UserPrincipal principal) {
        repository.findById(id).ifPresent(draft -> {
            visible(java.util.Optional.of(draft), principal);
            repository.delete(draft);
        });
    }

    private PosDraftEntity visible(java.util.Optional<PosDraftEntity> found, UserPrincipal principal) {
        PosDraftEntity draft = found.orElseThrow(() -> new ApiException(404, "Parked ticket not found"));
        boolean sameBranch = principal.branchId() == null
                ? principal.role() == Role.ADMIN || draft.getBranchId() == null
                : principal.branchId().equals(draft.getBranchId());
        if (!sameBranch) {
            throw new ApiException(404, "Parked ticket not found");
        }
        return draft;
    }

    private static String label(String label) {
        String trimmed = label == null ? "" : label.trim();
        if (trimmed.isEmpty()) {
            throw new ApiException(400, "Give the ticket a name, e.g. the table or the guest");
        }
        return trimmed.length() > 80 ? trimmed.substring(0, 80) : trimmed;
    }

    /** Counts {@code lines[].quantity} when present, for the list. */
    private static int itemCount(JsonNode payload) {
        JsonNode lines = payload.path("lines");
        if (!lines.isArray()) {
            return 0;
        }
        int count = 0;
        for (JsonNode line : lines) {
            count += Math.max(0, Math.min(999, line.path("quantity").asInt(1)));
        }
        return Math.min(count, 100_000);
    }

    private String name(UUID userId) {
        return userId == null ? null : userRepository.findById(userId).map(u -> u.getName()).orElse(null);
    }

    private DraftResponse toResponse(PosDraftEntity d) {
        return new DraftResponse(d.getId(), d.getLabel(), StoredJson.read(objectMapper, d.getPayload()), d.getItemCount(),
                d.getVersion(), d.getCreatedBy(), name(d.getCreatedBy()), d.getCreatedAt(), d.getUpdatedAt());
    }
}
