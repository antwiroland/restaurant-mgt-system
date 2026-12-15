package com.restaurantmanager.core.reservation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body for code lookup/cancel. The code travels in the body (not the URL) so it stays out of access logs. */
public record ReservationCodeRequest(
        @NotBlank @Size(max = 40) String code,
        @Size(max = 500) String reason
) {
}
