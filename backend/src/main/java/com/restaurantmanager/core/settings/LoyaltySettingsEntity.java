package com.restaurantmanager.core.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** Loyalty programme rules. */
@Entity
@Table(name = "settings_loyalty")
public class LoyaltySettingsEntity extends SettingsRow {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "enabled")
    private boolean enabled = true;

    @Column(name = "points_per_unit")
    private int pointsPerUnit = 1;

    @Column(name = "point_value", precision = 10, scale = 4)
    private BigDecimal pointValue = new BigDecimal("0.01");

    @Column(name = "min_redeem_points")
    private int minRedeemPoints = 0;

    @Column(name = "max_redeem_percent")
    private int maxRedeemPercent = 50;

    @Column(name = "eligible_order_types")
    private String eligibleOrderTypes = "PICKUP,DELIVERY,DINE_IN";

    @Column(name = "notify_on_earn")
    private boolean notifyOnEarn = true;

    public Integer getId() { return id; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getPointsPerUnit() { return pointsPerUnit; }
    public void setPointsPerUnit(int pointsPerUnit) { this.pointsPerUnit = pointsPerUnit; }
    public BigDecimal getPointValue() { return pointValue; }
    public void setPointValue(BigDecimal pointValue) { this.pointValue = pointValue; }
    public int getMinRedeemPoints() { return minRedeemPoints; }
    public void setMinRedeemPoints(int minRedeemPoints) { this.minRedeemPoints = minRedeemPoints; }
    public int getMaxRedeemPercent() { return maxRedeemPercent; }
    public void setMaxRedeemPercent(int maxRedeemPercent) { this.maxRedeemPercent = maxRedeemPercent; }
    public String getEligibleOrderTypes() { return eligibleOrderTypes; }
    public void setEligibleOrderTypes(String eligibleOrderTypes) { this.eligibleOrderTypes = eligibleOrderTypes; }
    public boolean isNotifyOnEarn() { return notifyOnEarn; }
    public void setNotifyOnEarn(boolean notifyOnEarn) { this.notifyOnEarn = notifyOnEarn; }
}
