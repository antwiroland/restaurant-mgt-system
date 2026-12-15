package com.restaurantmanager.core.table.access;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;
import java.util.UUID;

/**
 * Guards every guest endpoint addressed by a table's QR token (bill, order tracking, courses, waiter and bill
 * requests, splitting and paying, ratings): the request must carry the access token issued for that table after the
 * guest's phone number was checked. Endpoints about one order also check that the order is the guest's.
 */
@Component
public class TableGuestAccessInterceptor implements HandlerInterceptor {
    /** Paths the interceptor is registered on; each has a {@code {tableToken}} path variable. */
    public static final String[] PATHS = {
            "/orders/public/dine-in/tables/**",
            "/dining/public/tables/**",
            "/tables/public/*/requests",
    };

    public static final String GUEST_ATTRIBUTE = TableGuestAccessInterceptor.class.getName() + ".guest";

    private final TableGuestAccessService access;

    public TableGuestAccessInterceptor(TableGuestAccessService access) {
        this.access = access;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        @SuppressWarnings("unchecked")
        Map<String, String> vars = (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (vars == null || !vars.containsKey("tableToken")) {
            return true;
        }
        String tableToken = vars.get("tableToken");
        String token = request.getHeader(TableGuestAccessService.HEADER);
        String orderId = vars.get("orderId");
        TableGuestAccessService.Guest guest;
        if (orderId != null) {
            UUID id;
            try {
                id = UUID.fromString(orderId);
            } catch (IllegalArgumentException ex) {
                throw new com.restaurantmanager.core.common.ApiException(404, "Order not found");
            }
            guest = access.requireForOrder(tableToken, token, id);
        } else {
            guest = access.require(tableToken, token);
        }
        request.setAttribute(GUEST_ATTRIBUTE, guest);
        return true;
    }
}
