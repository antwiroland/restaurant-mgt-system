package com.restaurantmanager.core.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** Order behaviour. The organisation row (branch null) has every value; a branch row's null fields inherit it. */
@Entity
@Table(name = "settings_orders")
public class OrderSettingsEntity extends SettingsRow {
    @Id
    private UUID id = UUID.randomUUID();

    /** Null: the organisation row. */
    @Column(name = "branch_id")
    private UUID branchId;

    @Column(name = "accepting_online_orders")
    private Boolean acceptingOnlineOrders;

    @Column(name = "paused_message")
    private String pausedMessage;

    @Column(name = "pickup_enabled")
    private Boolean pickupEnabled;

    @Column(name = "delivery_enabled")
    private Boolean deliveryEnabled;

    @Column(name = "minimum_order_amount", precision = 12, scale = 2)
    private BigDecimal minimumOrderAmount;

    @Column(name = "customer_can_cancel_pending")
    private Boolean customerCanCancelPending;

    @Column(name = "unpaid_pickup_expiry_minutes")
    private Integer unpaidPickupExpiryMinutes;

    @Column(name = "group_order_idle_expiry_hours")
    private Integer groupOrderIdleExpiryHours;

    @Column(name = "feedback_window_days")
    private Integer feedbackWindowDays;

    @Column(name = "default_branch_id")
    private UUID defaultBranchId;

    public UUID getId() { return id; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public Boolean getAcceptingOnlineOrders() { return acceptingOnlineOrders; }
    public void setAcceptingOnlineOrders(Boolean acceptingOnlineOrders) { this.acceptingOnlineOrders = acceptingOnlineOrders; }
    public String getPausedMessage() { return pausedMessage; }
    public void setPausedMessage(String pausedMessage) { this.pausedMessage = pausedMessage; }
    public Boolean getPickupEnabled() { return pickupEnabled; }
    public void setPickupEnabled(Boolean pickupEnabled) { this.pickupEnabled = pickupEnabled; }
    public Boolean getDeliveryEnabled() { return deliveryEnabled; }
    public void setDeliveryEnabled(Boolean deliveryEnabled) { this.deliveryEnabled = deliveryEnabled; }
    public BigDecimal getMinimumOrderAmount() { return minimumOrderAmount; }
    public void setMinimumOrderAmount(BigDecimal minimumOrderAmount) { this.minimumOrderAmount = minimumOrderAmount; }
    public Boolean getCustomerCanCancelPending() { return customerCanCancelPending; }
    public void setCustomerCanCancelPending(Boolean customerCanCancelPending) { this.customerCanCancelPending = customerCanCancelPending; }
    public Integer getUnpaidPickupExpiryMinutes() { return unpaidPickupExpiryMinutes; }
    public void setUnpaidPickupExpiryMinutes(Integer unpaidPickupExpiryMinutes) { this.unpaidPickupExpiryMinutes = unpaidPickupExpiryMinutes; }
    public Integer getGroupOrderIdleExpiryHours() { return groupOrderIdleExpiryHours; }
    public void setGroupOrderIdleExpiryHours(Integer groupOrderIdleExpiryHours) { this.groupOrderIdleExpiryHours = groupOrderIdleExpiryHours; }
    public Integer getFeedbackWindowDays() { return feedbackWindowDays; }
    public void setFeedbackWindowDays(Integer feedbackWindowDays) { this.feedbackWindowDays = feedbackWindowDays; }
    public UUID getDefaultBranchId() { return defaultBranchId; }
    public void setDefaultBranchId(UUID defaultBranchId) { this.defaultBranchId = defaultBranchId; }
}
