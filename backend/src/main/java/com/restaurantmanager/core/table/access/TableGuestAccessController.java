package com.restaurantmanager.core.table.access;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Public: a guest who scanned a table's QR code enters their phone number to open its orders. */
@RestController
public class TableGuestAccessController {
    private final TableGuestAccessService access;

    public TableGuestAccessController(TableGuestAccessService access) {
        this.access = access;
    }

    @PostMapping("/tables/public/{tableToken}/access")
    public TableGuestAccessService.AccessGrant verify(@PathVariable String tableToken, @Valid @RequestBody VerifyRequest request,
                                                      HttpServletRequest http) {
        return access.verify(tableToken, request.phone(), clientIp(http), http.getHeader(TableGuestAccessService.HEADER));
    }

    static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma > 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        return realIp != null && !realIp.isBlank() ? realIp.trim() : request.getRemoteAddr();
    }

    public record VerifyRequest(@NotBlank @Size(max = 30) String phone) {}
}
