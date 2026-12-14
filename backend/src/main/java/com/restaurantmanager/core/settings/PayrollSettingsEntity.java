package com.restaurantmanager.core.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Payroll payment rules (deductions and contributions are payroll rules; see PayrollRulesPanel). */
@Entity
@Table(name = "settings_payroll")
public class PayrollSettingsEntity extends SettingsRow {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "disbursement_provider")
    private String disbursementProvider = "NONE";

    @Column(name = "payout_check_after_minutes")
    private int payoutCheckAfterMinutes = 5;

    @Column(name = "notify_payslips")
    private boolean notifyPayslips = true;

    public Integer getId() { return id; }
    public String getDisbursementProvider() { return disbursementProvider; }
    public void setDisbursementProvider(String disbursementProvider) { this.disbursementProvider = disbursementProvider; }
    public int getPayoutCheckAfterMinutes() { return payoutCheckAfterMinutes; }
    public void setPayoutCheckAfterMinutes(int payoutCheckAfterMinutes) { this.payoutCheckAfterMinutes = payoutCheckAfterMinutes; }
    public boolean isNotifyPayslips() { return notifyPayslips; }
    public void setNotifyPayslips(boolean notifyPayslips) { this.notifyPayslips = notifyPayslips; }
}
