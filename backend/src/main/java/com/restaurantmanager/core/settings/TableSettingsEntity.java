package com.restaurantmanager.core.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** Dine-in and reservation behaviour. The organisation row (branch null) has every value; a branch row's null fields inherit it. */
@Entity
@Table(name = "settings_tables")
public class TableSettingsEntity extends SettingsRow {
    @Id
    private UUID id = UUID.randomUUID();

    /** Null: the organisation row. */
    @Column(name = "branch_id")
    private UUID branchId;

    @Column(name = "qr_ordering_enabled")
    private Boolean qrOrderingEnabled;

    @Column(name = "online_reservations_enabled")
    private Boolean onlineReservationsEnabled;

    @Column(name = "reservation_hold_before_minutes")
    private Integer reservationHoldBeforeMinutes;

    @Column(name = "reservation_no_show_after_minutes")
    private Integer reservationNoShowAfterMinutes;

    @Column(name = "served_unpaid_alert_minutes")
    private Integer servedUnpaidAlertMinutes;

    @Column(name = "bill_waiting_alert_minutes")
    private Integer billWaitingAlertMinutes;

    public UUID getId() { return id; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public Boolean getQrOrderingEnabled() { return qrOrderingEnabled; }
    public void setQrOrderingEnabled(Boolean qrOrderingEnabled) { this.qrOrderingEnabled = qrOrderingEnabled; }
    public Boolean getOnlineReservationsEnabled() { return onlineReservationsEnabled; }
    public void setOnlineReservationsEnabled(Boolean onlineReservationsEnabled) { this.onlineReservationsEnabled = onlineReservationsEnabled; }
    public Integer getReservationHoldBeforeMinutes() { return reservationHoldBeforeMinutes; }
    public void setReservationHoldBeforeMinutes(Integer reservationHoldBeforeMinutes) { this.reservationHoldBeforeMinutes = reservationHoldBeforeMinutes; }
    public Integer getReservationNoShowAfterMinutes() { return reservationNoShowAfterMinutes; }
    public void setReservationNoShowAfterMinutes(Integer reservationNoShowAfterMinutes) { this.reservationNoShowAfterMinutes = reservationNoShowAfterMinutes; }
    public Integer getServedUnpaidAlertMinutes() { return servedUnpaidAlertMinutes; }
    public void setServedUnpaidAlertMinutes(Integer servedUnpaidAlertMinutes) { this.servedUnpaidAlertMinutes = servedUnpaidAlertMinutes; }
    public Integer getBillWaitingAlertMinutes() { return billWaitingAlertMinutes; }
    public void setBillWaitingAlertMinutes(Integer billWaitingAlertMinutes) { this.billWaitingAlertMinutes = billWaitingAlertMinutes; }
}
