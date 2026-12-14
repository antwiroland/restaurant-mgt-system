package com.restaurantmanager.core.settings;

import com.restaurantmanager.core.common.crypto.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Push, SMS and WhatsApp delivery, and which events notify. Credentials are encrypted at rest and never returned. */
@Entity
@Table(name = "settings_notifications")
public class NotificationSettingsEntity extends SettingsRow {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "push_provider")
    private String pushProvider = "LOG";

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "expo_access_token", length = 2048)
    private String expoAccessToken;

    @Column(name = "sms_provider")
    private String smsProvider = "LOG";

    @Column(name = "sms_sender_id")
    private String smsSenderId = "RestoMgr";

    @Column(name = "hubtel_client_id")
    private String hubtelClientId;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "hubtel_client_secret", length = 2048)
    private String hubtelClientSecret;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "arkesel_api_key", length = 2048)
    private String arkeselApiKey;

    @Column(name = "whatsapp_provider")
    private String whatsappProvider = "LOG";

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "whatsapp_access_token", length = 2048)
    private String whatsappAccessToken;

    @Column(name = "whatsapp_phone_number_id")
    private String whatsappPhoneNumberId;

    @Column(name = "whatsapp_template_name")
    private String whatsappTemplateName;

    @Column(name = "whatsapp_template_language")
    private String whatsappTemplateLanguage = "en";

    @Column(name = "default_country_code")
    private String defaultCountryCode = "233";

    @Column(name = "orders_push")
    private boolean ordersPush = true;

    @Column(name = "reservations_push")
    private boolean reservationsPush = true;

    @Column(name = "reservation_messages")
    private boolean reservationMessages = true;

    @Column(name = "payments_push")
    private boolean paymentsPush = true;

    @Column(name = "inventory_alerts")
    private boolean inventoryAlerts = true;

    @Column(name = "hr_push")
    private boolean hrPush = true;

    @Column(name = "payroll_push")
    private boolean payrollPush = true;

    public Integer getId() { return id; }
    public String getPushProvider() { return pushProvider; }
    public void setPushProvider(String pushProvider) { this.pushProvider = pushProvider; }
    public String getExpoAccessToken() { return expoAccessToken; }
    public void setExpoAccessToken(String expoAccessToken) { this.expoAccessToken = expoAccessToken; }
    public String getSmsProvider() { return smsProvider; }
    public void setSmsProvider(String smsProvider) { this.smsProvider = smsProvider; }
    public String getSmsSenderId() { return smsSenderId; }
    public void setSmsSenderId(String smsSenderId) { this.smsSenderId = smsSenderId; }
    public String getHubtelClientId() { return hubtelClientId; }
    public void setHubtelClientId(String hubtelClientId) { this.hubtelClientId = hubtelClientId; }
    public String getHubtelClientSecret() { return hubtelClientSecret; }
    public void setHubtelClientSecret(String hubtelClientSecret) { this.hubtelClientSecret = hubtelClientSecret; }
    public String getArkeselApiKey() { return arkeselApiKey; }
    public void setArkeselApiKey(String arkeselApiKey) { this.arkeselApiKey = arkeselApiKey; }
    public String getWhatsappProvider() { return whatsappProvider; }
    public void setWhatsappProvider(String whatsappProvider) { this.whatsappProvider = whatsappProvider; }
    public String getWhatsappAccessToken() { return whatsappAccessToken; }
    public void setWhatsappAccessToken(String whatsappAccessToken) { this.whatsappAccessToken = whatsappAccessToken; }
    public String getWhatsappPhoneNumberId() { return whatsappPhoneNumberId; }
    public void setWhatsappPhoneNumberId(String whatsappPhoneNumberId) { this.whatsappPhoneNumberId = whatsappPhoneNumberId; }
    public String getWhatsappTemplateName() { return whatsappTemplateName; }
    public void setWhatsappTemplateName(String whatsappTemplateName) { this.whatsappTemplateName = whatsappTemplateName; }
    public String getWhatsappTemplateLanguage() { return whatsappTemplateLanguage; }
    public void setWhatsappTemplateLanguage(String whatsappTemplateLanguage) { this.whatsappTemplateLanguage = whatsappTemplateLanguage; }
    public String getDefaultCountryCode() { return defaultCountryCode; }
    public void setDefaultCountryCode(String defaultCountryCode) { this.defaultCountryCode = defaultCountryCode; }
    public boolean isOrdersPush() { return ordersPush; }
    public void setOrdersPush(boolean ordersPush) { this.ordersPush = ordersPush; }
    public boolean isReservationsPush() { return reservationsPush; }
    public void setReservationsPush(boolean reservationsPush) { this.reservationsPush = reservationsPush; }
    public boolean isReservationMessages() { return reservationMessages; }
    public void setReservationMessages(boolean reservationMessages) { this.reservationMessages = reservationMessages; }
    public boolean isPaymentsPush() { return paymentsPush; }
    public void setPaymentsPush(boolean paymentsPush) { this.paymentsPush = paymentsPush; }
    public boolean isInventoryAlerts() { return inventoryAlerts; }
    public void setInventoryAlerts(boolean inventoryAlerts) { this.inventoryAlerts = inventoryAlerts; }
    public boolean isHrPush() { return hrPush; }
    public void setHrPush(boolean hrPush) { this.hrPush = hrPush; }
    public boolean isPayrollPush() { return payrollPush; }
    public void setPayrollPush(boolean payrollPush) { this.payrollPush = payrollPush; }
}
