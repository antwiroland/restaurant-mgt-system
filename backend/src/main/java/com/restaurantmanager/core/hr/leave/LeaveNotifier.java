package com.restaurantmanager.core.hr.leave;

import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.access.HrPermission;
import com.restaurantmanager.core.hr.access.HrUserPermissionRepository;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.notification.center.Notice;
import com.restaurantmanager.core.notification.center.NotificationCenter;
import com.restaurantmanager.core.notification.center.NotificationRecipients;
import com.restaurantmanager.core.notification.center.NotificationType;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Leave notifications through the central {@link NotificationCenter}: approvers when a request waits for them (and a
 * daily reminder while it keeps waiting), the employee when it is decided or cancelled. Approver lists are for
 * alerting only; who may actually decide is enforced by {@link LeaveService}.
 */
@Component
public class LeaveNotifier {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH);

    private final NotificationCenter notifications;
    private final UserRepository userRepository;
    private final HrUserPermissionRepository grantRepository;

    public LeaveNotifier(NotificationCenter notifications, UserRepository userRepository, HrUserPermissionRepository grantRepository) {
        this.notifications = notifications;
        this.userRepository = userRepository;
        this.grantRepository = grantRepository;
    }

    public void awaitingDecision(ApprovalStep step, EmployeeEntity employee, UUID branchId, LeaveTypeEntity type, LeaveRequestEntity request) {
        notifications.publish(Notice.of(NotificationType.LEAVE_AWAITING_DECISION, "leave:" + request.getId() + ":awaiting:" + step)
                .to(approvers(step, employee, branchId))
                .title("Leave Request to Review")
                .message(employee.fullName() + " requested " + what(type, request) + ". It is waiting for your decision.")
                .action("/hr/leave?focus=" + request.getId())
                .related("LeaveRequest", request.getId()));
    }

    /** A pending request is still waiting; once the leave has started HR is told as well. One reminder a day. */
    public void reminder(ApprovalStep step, EmployeeEntity employee, UUID branchId, LeaveTypeEntity type, LeaveRequestEntity request,
                         boolean started, LocalDate day) {
        Set<UUID> to = approvers(step, employee, branchId);
        if (started && step != ApprovalStep.HR) {
            to.addAll(approvers(ApprovalStep.HR, employee, branchId));
        }
        notifications.publish(Notice.of(started ? NotificationType.LEAVE_DECISION_OVERDUE : NotificationType.LEAVE_AWAITING_DECISION,
                        "leave:" + request.getId() + ":reminder:" + step + ":" + day)
                .to(to)
                .title(started ? "Leave Decision Overdue" : "Leave Request Still Waiting")
                .message(employee.fullName() + "'s " + what(type, request)
                        + (started ? " has started and still has no decision." : " is still waiting for a decision."))
                .action("/hr/leave?focus=" + request.getId())
                .related("LeaveRequest", request.getId()));
    }

    public void decided(EmployeeEntity employee, boolean approved, LeaveTypeEntity type, LeaveRequestEntity request) {
        notifications.publish(Notice.of(approved ? NotificationType.LEAVE_APPROVED : NotificationType.LEAVE_REJECTED,
                        "leave:" + request.getId() + ":" + (approved ? "approved" : "rejected"))
                .to(NotificationRecipients.employee(employee))
                .title(approved ? "Leave Application Approved" : "Leave Application Rejected")
                .message("Your " + what(type, request) + " request " + range(request)
                        + (approved ? " has been approved." : " has been rejected. Open it to see the reason."))
                .action("/hr/my-leave?focus=" + request.getId())
                .related("LeaveRequest", request.getId()));
    }

    public void cancelledByManager(EmployeeEntity employee, LeaveTypeEntity type, LeaveRequestEntity request) {
        notifications.publish(Notice.of(NotificationType.LEAVE_CANCELLED, "leave:" + request.getId() + ":cancelled")
                .to(NotificationRecipients.employee(employee))
                .title("Leave Cancelled")
                .message("Your " + what(type, request) + " " + range(request) + " was cancelled by a manager.")
                .action("/hr/my-leave?focus=" + request.getId())
                .related("LeaveRequest", request.getId()));
    }

    private static String what(LeaveTypeEntity type, LeaveRequestEntity request) {
        return type.getName().toLowerCase(Locale.ENGLISH);
    }

    private static String range(LeaveRequestEntity r) {
        return r.getEndDate().equals(r.getStartDate())
                ? "for " + DAY.format(r.getStartDate())
                : "from " + DAY.format(r.getStartDate()) + " to " + DAY.format(r.getEndDate());
    }

    private Set<UUID> approvers(ApprovalStep step, EmployeeEntity employee, UUID branchId) {
        Set<UUID> ids = new HashSet<>();
        switch (step) {
            case REPORTING_MANAGER -> {
                if (employee.getReportingManager() != null && employee.getReportingManager().getUserId() != null) {
                    ids.add(employee.getReportingManager().getUserId());
                }
            }
            case BRANCH_MANAGER -> userRepository.findByRoleAndActiveTrueOrderByNameAsc(Role.MANAGER).stream()
                    .filter(u -> u.getBranch() != null && u.getBranch().getId().equals(branchId))
                    .map(UserEntity::getId).forEach(ids::add);
            case HR -> {
                userRepository.findByRoleAndActiveTrueOrderByNameAsc(Role.ADMIN).forEach(u -> ids.add(u.getId()));
                // HR officers: central HR, or the HR officer of the employee's branch
                userRepository.findByRoleAndActiveTrueOrderByNameAsc(Role.HR).stream()
                        .filter(u -> u.getBranch() == null || u.getBranch().getId().equals(branchId))
                        .forEach(u -> ids.add(u.getId()));
                List<UUID> staff = userRepository.findByRoleInAndActiveTrueOrderByNameAsc(List.of(Role.MANAGER, Role.CASHIER)).stream()
                        .map(UserEntity::getId).toList();
                grantRepository.findByUserIdIn(staff).stream()
                        .filter(g -> g.getPermission() == HrPermission.LEAVE_MANAGE)
                        .forEach(g -> ids.add(g.getUserId()));
            }
        }
        if (employee.getUserId() != null) ids.remove(employee.getUserId());
        return ids;
    }
}
