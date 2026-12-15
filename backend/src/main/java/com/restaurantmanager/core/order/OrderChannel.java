package com.restaurantmanager.core.order;

import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.security.UserPrincipal;

/** Where an order was placed. Set by the server, never taken from the request body. */
public enum OrderChannel {
    POS,
    WEB,
    MOBILE,
    QR;

    /** Header customer apps send to say which app they are ("WEB" or "MOBILE"). */
    public static final String HEADER = "X-Client-Channel";

    /**
     * Staff -> POS; customers -> WEB when the web storefront says so, otherwise MOBILE (older app builds send
     * no header); no principal -> QR (public table ordering). The header only picks between the two customer apps.
     */
    public static OrderChannel resolve(UserPrincipal principal, String clientHeader) {
        if (principal == null) {
            return QR;
        }
        if (principal.role() != Role.CUSTOMER) {
            return POS;
        }
        return "WEB".equalsIgnoreCase(clientHeader == null ? null : clientHeader.trim()) ? WEB : MOBILE;
    }
}
