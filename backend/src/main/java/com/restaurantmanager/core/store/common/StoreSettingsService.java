package com.restaurantmanager.core.store.common;

import com.restaurantmanager.core.common.AuditAction;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class StoreSettingsService {
    private final StoreSettingsRepository repository;
    private final StoreAuditService audit;

    public StoreSettingsService(StoreSettingsRepository repository, StoreAuditService audit) {
        this.repository = repository;
        this.audit = audit;
    }

    /** The settings row (defaults when it has not been written yet). */
    @Transactional(readOnly = true)
    public StoreSettingsEntity current() {
        return repository.findById(StoreSettingsEntity.SINGLETON_ID).orElseGet(StoreSettingsEntity::new);
    }

    @Transactional(readOnly = true)
    public SettingsView view() {
        return SettingsView.from(current());
    }

    @Transactional
    public SettingsView update(SettingsRequest request, UUID actorId) {
        StoreSettingsEntity settings = repository.findById(StoreSettingsEntity.SINGLETON_ID).orElseGet(StoreSettingsEntity::new);
        settings.setRequireDepartmentEndorsement(request.requireDepartmentEndorsement());
        settings.setAllowSelfApproval(request.allowSelfApproval());
        settings.setDefaultReturnDays(request.defaultReturnDays());
        settings.setExpiryWarningDays(request.expiryWarningDays());
        settings.setUpdatedBy(actorId);
        StoreSettingsEntity saved = repository.save(settings);
        audit.log(actorId, AuditAction.STORE_CONFIG_CHANGED, "StoreSettings", null, Map.of(
                "requireDepartmentEndorsement", request.requireDepartmentEndorsement(),
                "allowSelfApproval", request.allowSelfApproval(),
                "defaultReturnDays", request.defaultReturnDays(),
                "expiryWarningDays", request.expiryWarningDays()));
        return SettingsView.from(saved);
    }

    public record SettingsRequest(boolean requireDepartmentEndorsement, boolean allowSelfApproval,
                                  @Min(0) @Max(365) int defaultReturnDays, @Min(0) @Max(365) int expiryWarningDays) {}

    public record SettingsView(boolean requireDepartmentEndorsement, boolean allowSelfApproval, int defaultReturnDays,
                               int expiryWarningDays, Instant updatedAt) {
        static SettingsView from(StoreSettingsEntity e) {
            return new SettingsView(e.isRequireDepartmentEndorsement(), e.isAllowSelfApproval(), e.getDefaultReturnDays(),
                    e.getExpiryWarningDays(), e.getUpdatedAt());
        }
    }
}
