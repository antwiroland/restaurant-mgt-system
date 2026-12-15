package com.restaurantmanager.core.security;

import com.restaurantmanager.core.config.RateLimitProps;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTest {

    private static MockHttpServletResponse send(RateLimitFilter filter, String path, String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.addHeader("X-Forwarded-For", ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    private static RateLimitFilter filter(int tableAccess, int codes) {
        RateLimitProps props = new RateLimitProps();
        props.setTableAccessRequests(tableAccess);
        props.setCodeLookupRequests(codes);
        return new RateLimitFilter(props);
    }

    @Test
    void tablePhoneChecks_haveTheirOwnBudget_separateFromCodeLookups() throws Exception {
        RateLimitFilter filter = filter(3, 2);
        // order-tracking lookups use up the code budget...
        assertThat(send(filter, "/orders/public/track", "41.0.0.1").getStatus()).isEqualTo(200);
        assertThat(send(filter, "/orders/public/track", "41.0.0.1").getStatus()).isEqualTo(200);
        assertThat(send(filter, "/orders/public/track", "41.0.0.1").getStatus()).isEqualTo(429);
        // ...without blocking the same guest's phone check
        for (int i = 0; i < 3; i++) {
            assertThat(send(filter, "/tables/public/tok/access", "41.0.0.1").getStatus()).isEqualTo(200);
        }
        MockHttpServletResponse blocked = send(filter, "/tables/public/tok/access", "41.0.0.1");
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isNotNull();
        assertThat(Integer.parseInt(blocked.getHeader("Retry-After"))).isBetween(1, 60);
    }

    @Test
    void eachClientAddressHasItsOwnBudget() throws Exception {
        RateLimitFilter filter = filter(1, 20);
        assertThat(send(filter, "/tables/public/tok/access", "41.0.0.1").getStatus()).isEqualTo(200);
        assertThat(send(filter, "/tables/public/tok/access", "41.0.0.1").getStatus()).isEqualTo(429);
        // another guest (the web proxy now passes the browser's address on)
        assertThat(send(filter, "/tables/public/tok/access", "41.0.0.2").getStatus()).isEqualTo(200);
    }
}
