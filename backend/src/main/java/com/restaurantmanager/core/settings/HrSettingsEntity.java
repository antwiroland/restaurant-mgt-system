package com.restaurantmanager.core.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** General HR rules not covered by the attendance, scheduling and overtime policies. */
@Entity
@Table(name = "settings_hr")
public class HrSettingsEntity extends SettingsRow {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "clock_pin_max_attempts")
    private int clockPinMaxAttempts = 5;

    @Column(name = "clock_pin_lockout_minutes")
    private int clockPinLockoutMinutes = 15;

    @Column(name = "leave_non_working_days")
    private String leaveNonWorkingDays = "SAT,SUN";

    public Integer getId() { return id; }
    public int getClockPinMaxAttempts() { return clockPinMaxAttempts; }
    public void setClockPinMaxAttempts(int clockPinMaxAttempts) { this.clockPinMaxAttempts = clockPinMaxAttempts; }
    public int getClockPinLockoutMinutes() { return clockPinLockoutMinutes; }
    public void setClockPinLockoutMinutes(int clockPinLockoutMinutes) { this.clockPinLockoutMinutes = clockPinLockoutMinutes; }
    public String getLeaveNonWorkingDays() { return leaveNonWorkingDays; }
    public void setLeaveNonWorkingDays(String leaveNonWorkingDays) { this.leaveNonWorkingDays = leaveNonWorkingDays; }
}
