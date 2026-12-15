package com.restaurantmanager.core.table.access;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class TableGuestAccessConfig implements WebMvcConfigurer {
    private final TableGuestAccessInterceptor interceptor;

    public TableGuestAccessConfig(TableGuestAccessInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns(TableGuestAccessInterceptor.PATHS);
    }
}
