package com.restaurantmanager.core.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Bodies for the public tracking endpoints. Codes travel in the body so they stay out of URLs and logs. */
public final class OrderTrackRequests {
    private OrderTrackRequests() {
    }

    public record Track(@NotBlank @Size(max = 40) String code, @Size(max = 400) String accessToken) {
    }

    public record VerifyRequest(@NotBlank @Size(max = 40) String code) {
    }

    public record Verify(@NotBlank @Size(max = 40) String code, @NotBlank @Pattern(regexp = "[0-9]{4,8}") String otp) {
    }

    public record VerifyChallenge(String phoneMasked, long expiresInSeconds, long resendAfterSeconds) {
    }

    public record AccessGrant(String accessToken, long expiresInSeconds) {
    }
}
