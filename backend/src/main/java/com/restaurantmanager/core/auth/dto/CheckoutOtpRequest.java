package com.restaurantmanager.core.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Guest checkout sign-in: the SMS code proves the phone; {@code name} is used only when a new account is created. */
public record CheckoutOtpRequest(
        @NotBlank @Size(max = 20) String phone,
        @NotBlank @Pattern(regexp = "[0-9]{4,8}") String code,
        @Size(max = 120) String name
) {
}
