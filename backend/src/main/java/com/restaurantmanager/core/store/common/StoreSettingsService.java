package com.restaurantmanager.core.store.common;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Reads the store rules. They are changed in Settings > Store (SettingsAdminService), which checks who may change them,
 * guards against overwriting someone else's change, and audits every change with before and after values.
 */
@Service
public class StoreSettingsService {
    private final StoreSettingsRepository repository;

    public StoreSettingsService(StoreSettingsRepository repository) {
        this.repository = repository;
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

    public record SettingsView(boolean requireDepartmentEndorsement, boolean allowSelfApproval, int defaultReturnDays,
                               int expiryWarningDays, String requisitionApprovalMode, String requisitionApprovalModeLabel,
                               boolean requireSignedWaybill, Instant updatedAt) {
        static SettingsView from(StoreSettingsEntity e) {
            return new SettingsView(e.isRequireDepartmentEndorsement(), e.isAllowSelfApproval(), e.getDefaultReturnDays(),
                    e.getExpiryWarningDays(), e.getRequisitionApprovalMode().name(), e.getRequisitionApprovalMode().label(),
                    e.isRequireSignedWaybill(), e.getUpdatedAt());
        }
    }
}
