package com.restaurantmanager.core.hr;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Removes HR rows between integration tests, in foreign-key order (HR tables reference users and branches). */
@Component
public class HrTestCleanup {
    private final EntityManager entityManager;

    public HrTestCleanup(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** Full clean for H2 tests, where nothing is seeded. */
    @Transactional
    public void clean() {
        cleanEmployees();
        entityManager.createQuery("delete from ShiftTemplateEntity").executeUpdate();
        entityManager.createQuery("delete from SchedulingPolicyEntity").executeUpdate();
        entityManager.createQuery("delete from AttendancePolicyEntity").executeUpdate();
        entityManager.createQuery("delete from PayrollRuleEntity").executeUpdate();
        entityManager.createQuery("delete from TipRuleEntity").executeUpdate();
        entityManager.createQuery("delete from LeavePolicyEntity").executeUpdate();
        entityManager.createQuery("delete from LeaveTypeEntity").executeUpdate();
        entityManager.createQuery("delete from OvertimeRuleEntity").executeUpdate();
        entityManager.createQuery("delete from PublicHolidayEntity").executeUpdate();
        entityManager.createQuery("delete from PositionEntity").executeUpdate();
        entityManager.createQuery("delete from DepartmentEntity").executeUpdate();
        entityManager.createQuery("delete from HrSequenceEntity").executeUpdate();
    }

    /** Keeps migration-seeded departments, positions and sequences (PostgreSQL/Flyway tests). */
    @Transactional
    public void cleanEmployees() {
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.training.TrainingEnrollmentEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.training.TrainingRecommendationEntity").executeUpdate();
        entityManager.createQuery("update com.restaurantmanager.core.hr.training.TrainingCourseEntity c set c.prerequisiteCourseId = null").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.training.TrainingCourseEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.performance.ReviewRatingEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.performance.ReviewEvaluationEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.performance.ReviewEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.performance.ReviewCycleEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.performance.ReviewCriterionEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.performance.ReviewTemplateEntity").executeUpdate();
        entityManager.createQuery("delete from InterviewEntity").executeUpdate();
        entityManager.createQuery("delete from ApplicationEventEntity").executeUpdate();
        entityManager.createQuery("delete from ApplicationEntity").executeUpdate();
        entityManager.createQuery("delete from CandidateDocumentEntity").executeUpdate();
        entityManager.createQuery("delete from CandidateEntity").executeUpdate();
        entityManager.createQuery("delete from VacancyEntity").executeUpdate();
        entityManager.createQuery("delete from TipAllocationEntity").executeUpdate();
        entityManager.createQuery("delete from TipPoolEntity").executeUpdate();
        entityManager.createQuery("update TimesheetEntity t set t.payrollRunId = null").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.payroll.RecurringInstallmentEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.payroll.RecurringDeductionEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.payroll.disbursement.PayoutEventEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.payroll.disbursement.PayoutItemEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.payroll.disbursement.PayoutBatchEntity").executeUpdate();
        entityManager.createQuery("delete from PayslipLineEntity").executeUpdate();
        entityManager.createQuery("delete from PayslipEntity").executeUpdate();
        entityManager.createQuery("delete from PayrollAdjustmentEntity").executeUpdate();
        entityManager.createQuery("delete from PayrollRunEntity").executeUpdate();
        entityManager.createQuery("delete from LeaveTransactionEntity").executeUpdate();
        entityManager.createQuery("delete from LeaveBalanceEntity").executeUpdate();
        entityManager.createQuery("delete from LeaveApprovalEntity").executeUpdate();
        entityManager.createQuery("delete from LeaveRequestEntity").executeUpdate();
        entityManager.createQuery("delete from TimesheetLineEntity").executeUpdate();
        entityManager.createQuery("delete from TimesheetEntity").executeUpdate();
        entityManager.createQuery("delete from OvertimeRequestEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.device.DeviceEventEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.device.EmployeeDeviceIdEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.device.AttendanceDeviceEntity").executeUpdate();
        entityManager.createQuery("delete from com.restaurantmanager.core.hr.device.AttendanceGatewayEntity").executeUpdate();
        entityManager.createQuery("delete from AttendanceEventEntity").executeUpdate();
        entityManager.createQuery("delete from AttendanceCorrectionEntity").executeUpdate();
        entityManager.createQuery("delete from AttendanceBreakEntity").executeUpdate();
        entityManager.createQuery("update TimeEntryEntity t set t.employeeId = null").executeUpdate();
        entityManager.createQuery("delete from TimeEntryEntity t where t.userId is null").executeUpdate();
        entityManager.createQuery("delete from SwapRequestEntity").executeUpdate();
        entityManager.createQuery("delete from AvailabilityEntity").executeUpdate();
        entityManager.createQuery("update WorkScheduleEntity s set s.employeeId = null, s.templateId = null").executeUpdate();
        entityManager.createQuery("delete from BranchAssignmentEntity").executeUpdate();
        entityManager.createQuery("delete from HrUserBranchAccessEntity").executeUpdate();
        entityManager.createQuery("delete from ContractEntity").executeUpdate();
        entityManager.createQuery("delete from EmployeeDocumentEntity").executeUpdate();
        entityManager.createQuery("delete from EmergencyContactEntity").executeUpdate();
        entityManager.createQuery("update DepartmentEntity d set d.headEmployeeId = null").executeUpdate();
        entityManager.createQuery("update EmployeeEntity e set e.reportingManager = null").executeUpdate();
        entityManager.createQuery("delete from EmployeeEntity").executeUpdate();
        entityManager.createQuery("delete from HrUserPermissionEntity").executeUpdate();
    }
}
