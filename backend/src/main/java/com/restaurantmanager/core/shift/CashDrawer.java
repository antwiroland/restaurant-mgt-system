package com.restaurantmanager.core.shift;

import com.restaurantmanager.core.common.ApiException;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Finds the drawer (open cash shift) that cash goes into or comes out of. Cash is always the responsibility of the
 * staff member who physically takes or hands back the money, so it belongs to their open shift.
 */
@Component
public class CashDrawer {
    private final CashierShiftRepository shiftRepository;
    private final com.restaurantmanager.core.settings.SettingsService settings;

    public CashDrawer(CashierShiftRepository shiftRepository, com.restaurantmanager.core.settings.SettingsService settings) {
        this.shiftRepository = shiftRepository;
        this.settings = settings;
    }

    /**
     * The open shift of this staff member, for cash they are about to take or hand back. Without one it is refused
     * (unless Settings > Payments allows cash without an open shift, when the cash is not tied to any shift).
     */
    public UUID shiftForCash(UUID staffUserId) {
        UUID shiftId = shiftRepository.findFirstByCashierIdAndStatusOrderByOpenedAtDesc(staffUserId, ShiftStatus.OPEN)
                .map(CashierShiftEntity::getId)
                .orElse(null);
        if (shiftId == null && settings.payments().requireOpenShiftForCash()) {
            throw new ApiException(409, "Open a cash shift before handling cash (Shifts page)");
        }
        return shiftId;
    }
}
