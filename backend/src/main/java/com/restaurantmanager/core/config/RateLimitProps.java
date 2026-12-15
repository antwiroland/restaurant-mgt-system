package com.restaurantmanager.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProps {
    private boolean enabled = true;
    private int authRequests = 20;
    private int authWindowSeconds = 60;
    private int pinRequests = 5;
    private int pinWindowSeconds = 300;
    private int publicRequests = 120;
    private int publicWindowSeconds = 60;
    /** POS staff clock (PIN entry). Per-employee lockout stops guessing one PIN; this caps sprays across employees. */
    private int codeLookupRequests = 20;
    private int codeLookupWindowSeconds = 60;
    /** Table QR phone checks (POST /tables/public/{token}/access) per client address. */
    private int tableAccessRequests = 20;
    private int tableAccessWindowSeconds = 60;
    private int hrClockRequests = 60;
    private int hrClockWindowSeconds = 60;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getAuthRequests() {
        return authRequests;
    }

    public void setAuthRequests(int authRequests) {
        this.authRequests = authRequests;
    }

    public int getAuthWindowSeconds() {
        return authWindowSeconds;
    }

    public void setAuthWindowSeconds(int authWindowSeconds) {
        this.authWindowSeconds = authWindowSeconds;
    }

    public int getPinRequests() {
        return pinRequests;
    }

    public void setPinRequests(int pinRequests) {
        this.pinRequests = pinRequests;
    }

    public int getPinWindowSeconds() {
        return pinWindowSeconds;
    }

    public void setPinWindowSeconds(int pinWindowSeconds) {
        this.pinWindowSeconds = pinWindowSeconds;
    }

    public int getPublicRequests() {
        return publicRequests;
    }

    public void setPublicRequests(int publicRequests) {
        this.publicRequests = publicRequests;
    }

    public int getPublicWindowSeconds() {
        return publicWindowSeconds;
    }

    public void setPublicWindowSeconds(int publicWindowSeconds) {
        this.publicWindowSeconds = publicWindowSeconds;
    }

    public int getHrClockRequests() {
        return hrClockRequests;
    }

    public void setHrClockRequests(int hrClockRequests) {
        this.hrClockRequests = hrClockRequests;
    }

    public int getHrClockWindowSeconds() {
        return hrClockWindowSeconds;
    }

    public void setHrClockWindowSeconds(int hrClockWindowSeconds) {
        this.hrClockWindowSeconds = hrClockWindowSeconds;
    }

    public int getTableAccessRequests() {
        return tableAccessRequests;
    }

    public void setTableAccessRequests(int tableAccessRequests) {
        this.tableAccessRequests = tableAccessRequests;
    }

    public int getTableAccessWindowSeconds() {
        return tableAccessWindowSeconds;
    }

    public void setTableAccessWindowSeconds(int tableAccessWindowSeconds) {
        this.tableAccessWindowSeconds = tableAccessWindowSeconds;
    }

    public int getCodeLookupRequests() {
        return codeLookupRequests;
    }

    public void setCodeLookupRequests(int codeLookupRequests) {
        this.codeLookupRequests = codeLookupRequests;
    }

    public int getCodeLookupWindowSeconds() {
        return codeLookupWindowSeconds;
    }

    public void setCodeLookupWindowSeconds(int codeLookupWindowSeconds) {
        this.codeLookupWindowSeconds = codeLookupWindowSeconds;
    }
}
