package com.restaurantmanager.core.config;

import com.restaurantmanager.core.common.SecureCodes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SecureCodesConfig {
    @Bean
    public SecureCodes secureCodes(SecurityProps securityProps) {
        return new SecureCodes(securityProps.getJwt().getSecret());
    }
}
