package com.restaurantmanager.core.settings;

import com.restaurantmanager.core.common.crypto.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Customer payment gateway and accepted methods. The Paystack secret key is encrypted at rest and never returned. */
@Entity
@Table(name = "settings_payments")
public class PaymentSettingsEntity extends SettingsRow {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "gateway")
    private String gateway = "SIMULATED";

    @Column(name = "paystack_environment")
    private String paystackEnvironment = "TEST";

    @Column(name = "paystack_public_key")
    private String paystackPublicKey;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "paystack_secret_key", length = 2048)
    private String paystackSecretKey;

    @Column(name = "callback_url")
    private String callbackUrl;

    @Column(name = "cash_enabled")
    private boolean cashEnabled = true;

    @Column(name = "mobile_money_enabled")
    private boolean mobileMoneyEnabled = true;

    @Column(name = "card_enabled")
    private boolean cardEnabled = true;

    @Column(name = "online_channels")
    private String onlineChannels = "mobile_money,card";

    @Column(name = "require_open_shift_for_cash")
    private boolean requireOpenShiftForCash = true;

    @Column(name = "pending_check_after_minutes")
    private int pendingCheckAfterMinutes = 15;

    public Integer getId() { return id; }
    public String getGateway() { return gateway; }
    public void setGateway(String gateway) { this.gateway = gateway; }
    public String getPaystackEnvironment() { return paystackEnvironment; }
    public void setPaystackEnvironment(String paystackEnvironment) { this.paystackEnvironment = paystackEnvironment; }
    public String getPaystackPublicKey() { return paystackPublicKey; }
    public void setPaystackPublicKey(String paystackPublicKey) { this.paystackPublicKey = paystackPublicKey; }
    public String getPaystackSecretKey() { return paystackSecretKey; }
    public void setPaystackSecretKey(String paystackSecretKey) { this.paystackSecretKey = paystackSecretKey; }
    public String getCallbackUrl() { return callbackUrl; }
    public void setCallbackUrl(String callbackUrl) { this.callbackUrl = callbackUrl; }
    public boolean isCashEnabled() { return cashEnabled; }
    public void setCashEnabled(boolean cashEnabled) { this.cashEnabled = cashEnabled; }
    public boolean isMobileMoneyEnabled() { return mobileMoneyEnabled; }
    public void setMobileMoneyEnabled(boolean mobileMoneyEnabled) { this.mobileMoneyEnabled = mobileMoneyEnabled; }
    public boolean isCardEnabled() { return cardEnabled; }
    public void setCardEnabled(boolean cardEnabled) { this.cardEnabled = cardEnabled; }
    public String getOnlineChannels() { return onlineChannels; }
    public void setOnlineChannels(String onlineChannels) { this.onlineChannels = onlineChannels; }
    public boolean isRequireOpenShiftForCash() { return requireOpenShiftForCash; }
    public void setRequireOpenShiftForCash(boolean requireOpenShiftForCash) { this.requireOpenShiftForCash = requireOpenShiftForCash; }
    public int getPendingCheckAfterMinutes() { return pendingCheckAfterMinutes; }
    public void setPendingCheckAfterMinutes(int pendingCheckAfterMinutes) { this.pendingCheckAfterMinutes = pendingCheckAfterMinutes; }
}
