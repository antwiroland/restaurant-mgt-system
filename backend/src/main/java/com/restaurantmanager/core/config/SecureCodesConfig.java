package com.restaurantmanager.core.config;

import com.restaurantmanager.core.common.SecureCodes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;

/**
 * Keys for reservation and tracking codes. {@code app.codes.secret} defaults to the JWT secret, so existing codes keep
 * working; set it explicitly (to the current JWT secret) before rotating the JWT secret. To rotate the codes secret,
 * move the old value into {@code app.codes.previous-secrets} (comma-separated).
 */
@Configuration
public class SecureCodesConfig {
    @Bean
    public SecureCodes secureCodes(SecurityProps securityProps,
                                   @Value("${app.codes.secret:}") String codesSecret,
                                   @Value("${app.codes.previous-secrets:}") String previousSecrets) {
        String secret = codesSecret == null || codesSecret.isBlank() ? securityProps.getJwt().getSecret() : codesSecret;
        return new SecureCodes(secret, Arrays.stream(previousSecrets.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList());
    }
}
