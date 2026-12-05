package com.restaurantmanager.core.store.waybill;

import jakarta.persistence.Basic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** The recipient's signature on a waybill, as a normalised PNG. Served only to people allowed to see it. */
@Entity
@Immutable
@Table(name = "store_waybill_signatures")
public class WaybillSignatureEntity {
    @Id
    private UUID id;

    @Column(name = "waybill_id", nullable = false, unique = true)
    private UUID waybillId;

    @Column(name = "signer_user_id", nullable = false)
    private UUID signerUserId;

    @Column(name = "signer_name", nullable = false, length = 160)
    private String signerName;

    @Basic(fetch = FetchType.LAZY)
    @JdbcTypeCode(SqlTypes.VARBINARY)
    @Column(name = "image_png", nullable = false, length = 1_000_000)
    private byte[] imagePng;

    @Column(name = "image_sha256", nullable = false, length = 64)
    private String imageSha256;

    /** Whose session captured it: the recipient's own, or the storekeeper's terminal after the recipient's PIN. */
    @Column(name = "captured_by_user_id", nullable = false)
    private UUID capturedByUserId;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", length = 300)
    private String userAgent;

    @Column(name = "signed_at", nullable = false)
    private Instant signedAt;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (signedAt == null) {
            signedAt = Instant.now();
        }
    }

    public UUID getId() { return id; }
    public UUID getWaybillId() { return waybillId; }
    public void setWaybillId(UUID waybillId) { this.waybillId = waybillId; }
    public UUID getSignerUserId() { return signerUserId; }
    public void setSignerUserId(UUID signerUserId) { this.signerUserId = signerUserId; }
    public String getSignerName() { return signerName; }
    public void setSignerName(String signerName) { this.signerName = signerName; }
    public byte[] getImagePng() { return imagePng; }
    public void setImagePng(byte[] imagePng) { this.imagePng = imagePng; }
    public String getImageSha256() { return imageSha256; }
    public void setImageSha256(String imageSha256) { this.imageSha256 = imageSha256; }
    public UUID getCapturedByUserId() { return capturedByUserId; }
    public void setCapturedByUserId(UUID capturedByUserId) { this.capturedByUserId = capturedByUserId; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }
    public Instant getSignedAt() { return signedAt; }
    public void setSignedAt(Instant signedAt) { this.signedAt = signedAt; }
}
