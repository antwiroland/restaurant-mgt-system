package com.restaurantmanager.core.setup;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Public first-administrator setup. Every write needs the setup token in the {@code X-Setup-Token} header. */
@RestController
@RequestMapping("/setup")
public class SetupController {
    private final SetupService setupService;

    public SetupController(SetupService setupService) {
        this.setupService = setupService;
    }

    @GetMapping("/status")
    public SetupService.SetupStatus status() {
        return setupService.status();
    }

    @PostMapping("/admin")
    @ResponseStatus(HttpStatus.CREATED)
    public SetupService.SetupResult complete(@Valid @RequestBody SetupService.SetupRequest request,
                                             @RequestHeader(value = "X-Setup-Token", required = false) String token,
                                             HttpServletRequest http) {
        return setupService.complete(request, token, http.getRemoteAddr());
    }
}
