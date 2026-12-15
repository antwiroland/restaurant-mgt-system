package com.restaurantmanager.core.notification.center;

import com.restaurantmanager.core.settings.NotificationCategory;

/**
 * Every business event that tells someone to act. Each type fixes its module (filtering and icon), the Settings ›
 * Notifications category that can switch its push off, the default action button and priority. Add a constant here
 * rather than building a notification feature inside a module.
 */
public enum NotificationType {
    // ---------------------------------------------------------------- HR
    INTERVIEW_ASSIGNED(NotificationModule.HR, NotificationCategory.HR, "View Interview", NotificationPriority.HIGH),
    INTERVIEW_RESCHEDULED(NotificationModule.HR, NotificationCategory.HR, "View Interview", NotificationPriority.HIGH),
    INTERVIEW_CANCELLED(NotificationModule.HR, NotificationCategory.HR, "View Interviews", NotificationPriority.NORMAL),
    LEAVE_AWAITING_DECISION(NotificationModule.MANAGEMENT, NotificationCategory.HR, "Review Leave", NotificationPriority.HIGH),
    LEAVE_DECISION_OVERDUE(NotificationModule.MANAGEMENT, NotificationCategory.HR, "Review Leave", NotificationPriority.URGENT),
    LEAVE_APPROVED(NotificationModule.HR, NotificationCategory.HR, "View Leave", NotificationPriority.NORMAL),
    LEAVE_REJECTED(NotificationModule.HR, NotificationCategory.HR, "View Leave", NotificationPriority.NORMAL),
    LEAVE_CANCELLED(NotificationModule.HR, NotificationCategory.HR, "View Leave", NotificationPriority.NORMAL),
    PAYROLL_RELEASED(NotificationModule.PAYROLL, NotificationCategory.PAYROLL, "View Payroll", NotificationPriority.NORMAL),
    SALARY_PAID(NotificationModule.PAYROLL, NotificationCategory.PAYROLL, "View Payroll", NotificationPriority.NORMAL),
    TRAINING_ASSIGNED(NotificationModule.HR, NotificationCategory.HR, "View Training", NotificationPriority.NORMAL),
    TRAINING_UPDATED(NotificationModule.HR, NotificationCategory.HR, "View Training", NotificationPriority.NORMAL),
    TRAINING_REQUEST_TO_REVIEW(NotificationModule.MANAGEMENT, NotificationCategory.HR, "Review Request", NotificationPriority.NORMAL),
    TIMESHEET_RELEASED(NotificationModule.HR, NotificationCategory.HR, "View Timesheet", NotificationPriority.NORMAL),
    TIMESHEET_AWAITING_APPROVAL(NotificationModule.MANAGEMENT, NotificationCategory.HR, "Review Timesheets", NotificationPriority.HIGH),
    PERFORMANCE_REVIEW_ASSIGNED(NotificationModule.HR, NotificationCategory.HR, "Start Review", NotificationPriority.NORMAL),
    PERFORMANCE_REVIEW_RELEASED(NotificationModule.HR, NotificationCategory.HR, "View Review", NotificationPriority.NORMAL),
    SCHEDULE_PUBLISHED(NotificationModule.HR, NotificationCategory.HR, "View Schedule", NotificationPriority.NORMAL),
    SHIFT_CHANGED(NotificationModule.HR, NotificationCategory.HR, "View Schedule", NotificationPriority.HIGH),
    SHIFT_SWAP_REQUESTED(NotificationModule.MANAGEMENT, NotificationCategory.HR, "Review Swap", NotificationPriority.NORMAL),
    SHIFT_SWAP_DECIDED(NotificationModule.HR, NotificationCategory.HR, "View Schedule", NotificationPriority.NORMAL),
    SHIFTS_NEED_COVER(NotificationModule.MANAGEMENT, NotificationCategory.HR, "View Schedule", NotificationPriority.HIGH),
    OPEN_SHIFT_CLAIMED(NotificationModule.MANAGEMENT, NotificationCategory.HR, "View Schedule", NotificationPriority.LOW),

    // ---------------------------------------------------------------- Store
    REQUISITION_AWAITING_ENDORSEMENT(NotificationModule.STORE, NotificationCategory.INVENTORY, "Review Requisition", NotificationPriority.HIGH),
    REQUISITION_AWAITING_APPROVAL(NotificationModule.STORE, NotificationCategory.INVENTORY, "Review Requisition", NotificationPriority.HIGH),
    REQUISITION_READY_TO_ISSUE(NotificationModule.STORE, NotificationCategory.INVENTORY, "Process Requisition", NotificationPriority.HIGH),
    REQUISITION_APPROVED(NotificationModule.STORE, NotificationCategory.INVENTORY, "View Requisition", NotificationPriority.NORMAL),
    REQUISITION_REJECTED(NotificationModule.STORE, NotificationCategory.INVENTORY, "View Requisition", NotificationPriority.NORMAL),
    ITEMS_READY_FOR_COLLECTION(NotificationModule.STORE, NotificationCategory.INVENTORY, "View Waybill", NotificationPriority.HIGH),
    WAYBILL_AWAITING_SIGNATURE(NotificationModule.STORE, NotificationCategory.INVENTORY, "Sign / View Waybill", NotificationPriority.HIGH),
    WAYBILL_SIGNED_COPY_UPLOADED(NotificationModule.STORE, NotificationCategory.INVENTORY, "Review Waybill", NotificationPriority.NORMAL),
    REQUISITION_COMPLETED(NotificationModule.STORE, NotificationCategory.INVENTORY, "View Requisition", NotificationPriority.LOW),
    STORE_STOCK_LOW(NotificationModule.STORE, NotificationCategory.INVENTORY, "View Item", NotificationPriority.HIGH),
    DELIVERY_DISCREPANCY(NotificationModule.STORE, NotificationCategory.INVENTORY, "Review Delivery", NotificationPriority.HIGH),
    WRITE_OFF_AWAITING_APPROVAL(NotificationModule.MANAGEMENT, NotificationCategory.INVENTORY, "Review Write-off", NotificationPriority.NORMAL),
    DELIVERY_AWAITING_CONFIRMATION(NotificationModule.STORE, NotificationCategory.INVENTORY, "Review Delivery", NotificationPriority.NORMAL),

    // ---------------------------------------------------------------- Kitchen
    COURSE_RELEASE_REQUESTED(NotificationModule.KITCHEN, NotificationCategory.ORDERS, "View Table", NotificationPriority.HIGH),

    // ---------------------------------------------------------------- general
    SYSTEM_ALERT(NotificationModule.GENERAL, NotificationCategory.ALWAYS, "Open", NotificationPriority.NORMAL);

    private final NotificationModule module;
    private final NotificationCategory category;
    private final String actionLabel;
    private final NotificationPriority priority;

    NotificationType(NotificationModule module, NotificationCategory category, String actionLabel, NotificationPriority priority) {
        this.module = module;
        this.category = category;
        this.actionLabel = actionLabel;
        this.priority = priority;
    }

    public NotificationModule module() {
        return module;
    }

    public NotificationCategory category() {
        return category;
    }

    public String actionLabel() {
        return actionLabel;
    }

    public NotificationPriority priority() {
        return priority;
    }
}
