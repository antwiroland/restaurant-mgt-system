package com.restaurantmanager.core.settings;

import com.restaurantmanager.core.common.crypto.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Outgoing mail server (SMTP). The password is encrypted at rest and never returned. */
@Entity
@Table(name = "settings_mail")
public class MailSettingsEntity extends SettingsRow {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "enabled")
    private boolean enabled = false;

    @Column(name = "host")
    private String host;

    @Column(name = "port")
    private int port = 587;

    @Column(name = "username")
    private String username;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "password", length = 2048)
    private String password;

    @Column(name = "auth")
    private boolean auth = true;

    @Column(name = "security")
    private String security = "STARTTLS";

    @Column(name = "from_address")
    private String fromAddress;

    @Column(name = "from_name")
    private String fromName;

    @Column(name = "reply_to")
    private String replyTo;

    public Integer getId() { return id; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public int getPort() { return port; }
    public void setPort(int port) { this.port = port; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public boolean isAuth() { return auth; }
    public void setAuth(boolean auth) { this.auth = auth; }
    public String getSecurity() { return security; }
    public void setSecurity(String security) { this.security = security; }
    public String getFromAddress() { return fromAddress; }
    public void setFromAddress(String fromAddress) { this.fromAddress = fromAddress; }
    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }
    public String getReplyTo() { return replyTo; }
    public void setReplyTo(String replyTo) { this.replyTo = replyTo; }
}
