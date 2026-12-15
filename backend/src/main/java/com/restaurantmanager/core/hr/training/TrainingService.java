package com.restaurantmanager.core.hr.training;

import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.hr.access.HrAccessService;
import com.restaurantmanager.core.hr.access.HrAccessService.HrAccess;
import com.restaurantmanager.core.hr.access.HrPermission;
import com.restaurantmanager.core.hr.common.HrAuditService;
import com.restaurantmanager.core.hr.document.DocumentType;
import com.restaurantmanager.core.hr.document.HrDocumentService;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.hr.employee.EmployeeRepository;
import com.restaurantmanager.core.hr.employee.EmploymentStatus;
import com.restaurantmanager.core.hr.org.DepartmentEntity;
import com.restaurantmanager.core.hr.org.DepartmentRepository;
import com.restaurantmanager.core.hr.performance.EvaluationStatus;
import com.restaurantmanager.core.hr.performance.ReviewEntity;
import com.restaurantmanager.core.hr.performance.ReviewEvaluationEntity;
import com.restaurantmanager.core.hr.performance.ReviewEvaluationRepository;
import com.restaurantmanager.core.hr.performance.ReviewRepository;
import com.restaurantmanager.core.notification.center.Notice;
import com.restaurantmanager.core.notification.center.NotificationCenter;
import com.restaurantmanager.core.notification.center.NotificationType;
import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Training and development (HR phase 11).
 *
 * <p>{@code hr.training.manage} runs courses, enrolments, approvals, attendance, results, certificates, reports and
 * review recommendations, limited to the branches the user can see (a course with no branch is organisation-wide).
 * Employees see the course catalogue, request a place, withdraw their own request, and see their own record.
 *
 * <p>Places: a course with a maximum counts ENROLLED, COMPLETED, FAILED and INCOMPLETE enrolments. Expenditure is the
 * course's cost per participant times the participants who took part (COMPLETED, FAILED or INCOMPLETE). Training hours
 * are the hours attended when recorded, otherwise the course duration for completed enrolments.
 */
@Service
public class TrainingService {
    static final Set<EnrollmentStatus> TAKING_PLACE = EnumSet.of(EnrollmentStatus.ENROLLED, EnrollmentStatus.COMPLETED,
            EnrollmentStatus.FAILED, EnrollmentStatus.INCOMPLETE);
    static final Set<EnrollmentStatus> TOOK_PART = EnumSet.of(EnrollmentStatus.COMPLETED, EnrollmentStatus.FAILED, EnrollmentStatus.INCOMPLETE);
    private static final int EXPIRY_WARNING_DAYS = 60;

    private final TrainingCourseRepository courseRepository;
    private final TrainingEnrollmentRepository enrollmentRepository;
    private final TrainingRecommendationRepository recommendationRepository;
    private final EmployeeRepository employeeRepository;
    private final DepartmentRepository departmentRepository;
    private final BranchRepository branchRepository;
    private final ReviewRepository reviewRepository;
    private final ReviewEvaluationRepository evaluationRepository;
    private final HrDocumentService documentService;
    private final HrAccessService accessService;
    private final HrAuditService audit;
    private final NotificationCenter notifications;
    private final com.restaurantmanager.core.notification.center.NotificationRecipients recipients;
    private final ZoneId zone;

    public TrainingService(TrainingCourseRepository courseRepository, TrainingEnrollmentRepository enrollmentRepository,
                           TrainingRecommendationRepository recommendationRepository, EmployeeRepository employeeRepository,
                           DepartmentRepository departmentRepository, BranchRepository branchRepository,
                           ReviewRepository reviewRepository, ReviewEvaluationRepository evaluationRepository,
                           HrDocumentService documentService, HrAccessService accessService, HrAuditService audit,
                           NotificationCenter notifications, com.restaurantmanager.core.notification.center.NotificationRecipients recipients, @Value("${app.timezone:Africa/Accra}") String timeZone) {
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.recommendationRepository = recommendationRepository;
        this.employeeRepository = employeeRepository;
        this.departmentRepository = departmentRepository;
        this.branchRepository = branchRepository;
        this.reviewRepository = reviewRepository;
        this.evaluationRepository = evaluationRepository;
        this.documentService = documentService;
        this.accessService = accessService;
        this.audit = audit;
        this.notifications = notifications;
        this.recipients = recipients;
        this.zone = ZoneId.of(timeZone);
    }

    // ================================================================ courses

    @Transactional(readOnly = true)
    public List<CourseSummary> courses(UserPrincipal principal, CourseStatus status) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        List<TrainingCourseEntity> rows = courseRepository.findAllByOrderByStartDateDescTitleAsc().stream()
                .filter(c -> c.getBranchId() == null || access.canSeeBranch(c.getBranchId()))
                .filter(c -> status == null || c.getStatus() == status)
                .toList();
        Map<UUID, List<TrainingEnrollmentEntity>> enrollments = enrollmentRepository.findByCourseIdIn(rows.stream().map(TrainingCourseEntity::getId).toList())
                .stream().collect(Collectors.groupingBy(TrainingEnrollmentEntity::getCourseId));
        Map<UUID, String> branchNames = branchNames();
        return rows.stream().map(c -> summary(c, enrollments.getOrDefault(c.getId(), List.of()), branchNames)).toList();
    }

    @Transactional(readOnly = true)
    public CourseDetail course(UserPrincipal principal, UUID id) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        return detail(access, requireCourse(access, id));
    }

    @Transactional
    public CourseDetail createCourse(UserPrincipal principal, CourseRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        TrainingCourseEntity course = new TrainingCourseEntity();
        apply(access, course, request);
        course.setCreatedBy(access.userId());
        course = courseRepository.save(course);
        audit.log(access.userId(), AuditAction.HR_TRAINING_CHANGED, "TrainingCourse", course.getId(), Map.of("action", "COURSE_CREATED"));
        return detail(access, course);
    }

    @Transactional
    public CourseDetail updateCourse(UserPrincipal principal, UUID id, CourseRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        TrainingCourseEntity course = requireCourse(access, id);
        if (course.getStatus() == CourseStatus.CANCELLED || course.getStatus() == CourseStatus.COMPLETED) {
            throw new ApiException(409, "This course is " + course.getStatus().name().toLowerCase(Locale.ROOT));
        }
        if (request.maxParticipants() != null) {
            long taken = enrollmentRepository.countByCourseIdAndStatusIn(id, TAKING_PLACE);
            if (taken > request.maxParticipants()) {
                throw new ApiException(409, taken + " people already have a place; the maximum cannot be lower");
            }
        }
        apply(access, course, request);
        courseRepository.save(course);
        audit.log(access.userId(), AuditAction.HR_TRAINING_CHANGED, "TrainingCourse", id, Map.of("action", "COURSE_UPDATED"));
        return detail(access, course);
    }

    /** PLANNED → OPEN → IN_PROGRESS → COMPLETED, or CANCELLED (pending requests are rejected, places withdrawn). */
    @Transactional
    public CourseDetail changeStatus(UserPrincipal principal, UUID id, CourseStatus target) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        TrainingCourseEntity course = requireCourse(access, id);
        CourseStatus from = course.getStatus();
        boolean allowed = switch (target) {
            case PLANNED -> from == CourseStatus.OPEN;
            case OPEN -> from == CourseStatus.PLANNED;
            case IN_PROGRESS -> from == CourseStatus.PLANNED || from == CourseStatus.OPEN;
            case COMPLETED -> from == CourseStatus.IN_PROGRESS || from == CourseStatus.OPEN;
            case CANCELLED -> from != CourseStatus.COMPLETED && from != CourseStatus.CANCELLED;
        };
        if (!allowed) {
            throw new ApiException(409, "A " + from.name().toLowerCase(Locale.ROOT) + " course cannot become " + target.name().toLowerCase(Locale.ROOT));
        }
        List<TrainingEnrollmentEntity> enrollments = enrollmentRepository.findByCourseId(id);
        if (target == CourseStatus.COMPLETED && enrollments.stream().anyMatch(e -> e.getStatus() == EnrollmentStatus.ENROLLED)) {
            throw new ApiException(409, "Record a result (completed, failed or incomplete) for every participant first");
        }
        if (target == CourseStatus.CANCELLED) {
            for (TrainingEnrollmentEntity e : enrollments) {
                if (e.getStatus() == EnrollmentStatus.REQUESTED || e.getStatus() == EnrollmentStatus.ENROLLED) {
                    e.setStatus(e.getStatus() == EnrollmentStatus.REQUESTED ? EnrollmentStatus.REJECTED : EnrollmentStatus.WITHDRAWN);
                    e.setDecisionNote("Course cancelled");
                    e.setDecidedBy(access.userId());
                    e.setDecidedAt(Instant.now());
                    enrollmentRepository.save(e);
                }
            }
            notifyEmployees(NotificationType.TRAINING_UPDATED, "cancelled", enrollments.stream().map(TrainingEnrollmentEntity::getEmployeeId).toList(),
                    "Training Cancelled", "The " + trainingName(course) + startText(course) + " has been cancelled.", course.getId());
        }
        course.setStatus(target);
        courseRepository.save(course);
        audit.log(access.userId(), AuditAction.HR_TRAINING_CHANGED, "TrainingCourse", id, Map.of("action", "STATUS_" + target.name()));
        return detail(access, course);
    }

    private void apply(HrAccess access, TrainingCourseEntity c, CourseRequest r) {
        if (r.branchId() == null && !access.allBranches()) {
            throw new ApiException(403, "Only HR for every branch can create organisation-wide courses; choose your branch");
        }
        if (r.branchId() != null) {
            access.assertBranch(r.branchId());
            if (!branchRepository.existsById(r.branchId())) throw new ApiException(404, "Branch not found");
        }
        if (r.startDate() != null && r.endDate() != null && r.endDate().isBefore(r.startDate())) {
            throw new ApiException(400, "The course must end on or after its start");
        }
        if (r.prerequisiteCourseId() != null) {
            if (r.prerequisiteCourseId().equals(c.getId())) throw new ApiException(400, "A course cannot be its own prerequisite");
            if (!courseRepository.existsById(r.prerequisiteCourseId())) throw new ApiException(404, "Prerequisite course not found");
        }
        c.setTitle(r.title().trim());
        c.setDescription(blankToNull(r.description()));
        c.setCategory(blankToNull(r.category()));
        c.setDelivery(r.delivery() == null ? CourseDelivery.INTERNAL : r.delivery());
        c.setProvider(blankToNull(r.provider()));
        c.setTrainer(blankToNull(r.trainer()));
        c.setLocation(blankToNull(r.location()));
        c.setStartDate(r.startDate());
        c.setEndDate(r.endDate());
        c.setDurationHours(r.durationHours() == null ? BigDecimal.ZERO : r.durationHours().setScale(2, RoundingMode.HALF_UP));
        c.setCostPerParticipant(r.costPerParticipant() == null ? BigDecimal.ZERO : r.costPerParticipant().setScale(2, RoundingMode.HALF_UP));
        c.setMaxParticipants(r.maxParticipants());
        c.setPrerequisites(blankToNull(r.prerequisites()));
        c.setPrerequisiteCourseId(r.prerequisiteCourseId());
        c.setCertificateValidMonths(r.certificateValidMonths());
        c.setBranchId(r.branchId());
    }

    // ================================================================ enrolment

    /** HR assigns employees (individually, by department or by branch) to a course. Places and prerequisites are checked. */
    @Transactional
    public EnrollResult enroll(UserPrincipal principal, UUID courseId, EnrollRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        TrainingCourseEntity course = requireCourse(access, courseId);
        requireAcceptingPlaces(course);
        List<EmployeeEntity> chosen = resolveEmployees(access, request.employeeIds(), request.departmentIds(), request.branchIds());
        List<String> skipped = new ArrayList<>();
        List<UUID> notify = new ArrayList<>();
        int added = 0;
        for (EmployeeEntity employee : chosen) {
            Optional<TrainingEnrollmentEntity> existing = enrollmentRepository.findByCourseIdAndEmployeeId(courseId, employee.getId());
            if (existing.isPresent() && existing.get().getStatus() != EnrollmentStatus.REJECTED && existing.get().getStatus() != EnrollmentStatus.WITHDRAWN
                    && existing.get().getStatus() != EnrollmentStatus.REQUESTED) {
                skipped.add(employee.fullName() + ": already on the course");
                continue;
            }
            String problem = prerequisiteProblem(course, employee.getId());
            if (problem != null && !Boolean.TRUE.equals(request.overridePrerequisite())) {
                skipped.add(employee.fullName() + ": " + problem);
                continue;
            }
            if (!hasPlace(course)) {
                skipped.add(employee.fullName() + ": the course is full");
                continue;
            }
            TrainingEnrollmentEntity e = existing.orElseGet(TrainingEnrollmentEntity::new);
            boolean approvingRequest = e.getStatus() == EnrollmentStatus.REQUESTED;
            e.setCourseId(courseId);
            e.setEmployeeId(employee.getId());
            e.setBranchId(branchOf(employee));
            e.setStatus(EnrollmentStatus.ENROLLED);
            if (!approvingRequest) e.setSource(EnrollmentSource.ASSIGNED);
            e.setDecidedBy(access.userId());
            e.setDecidedAt(Instant.now());
            e.setCreatedBy(e.getCreatedBy() == null ? access.userId() : e.getCreatedBy());
            enrollmentRepository.saveAndFlush(e);
            notify.add(employee.getId());
            added++;
        }
        if (added > 0) {
            audit.log(access.userId(), AuditAction.HR_TRAINING_ENROLLMENT_CHANGED, "TrainingCourse", courseId,
                    Map.of("action", "ENROLLED", "count", added));
            notifyEmployees(NotificationType.TRAINING_ASSIGNED, "assigned", notify, "New Training Assigned",
                    "You have been assigned to the " + trainingName(course) + startText(course) + ".", courseId);
        }
        return new EnrollResult(added, skipped, detail(access, course));
    }

    /** Approve (taking a place) or reject a request. */
    @Transactional
    public EnrollmentView decide(UserPrincipal principal, UUID enrollmentId, DecisionRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        TrainingEnrollmentEntity e = requireEnrollment(access, enrollmentId);
        if (e.getStatus() != EnrollmentStatus.REQUESTED) {
            throw new ApiException(409, "Only pending requests can be approved or rejected");
        }
        TrainingCourseEntity course = courseRepository.findById(e.getCourseId()).orElseThrow();
        if (request.approve()) {
            requireAcceptingPlaces(course);
            String problem = prerequisiteProblem(course, e.getEmployeeId());
            if (problem != null && !Boolean.TRUE.equals(request.overridePrerequisite())) {
                throw new ApiException(409, problem);
            }
            if (!hasPlace(course)) {
                throw new ApiException(409, "The course is full");
            }
            e.setStatus(EnrollmentStatus.ENROLLED);
        } else {
            e.setStatus(EnrollmentStatus.REJECTED);
        }
        e.setDecisionNote(blankToNull(request.note()));
        e.setDecidedBy(access.userId());
        e.setDecidedAt(Instant.now());
        enrollmentRepository.save(e);
        audit.log(access.userId(), AuditAction.HR_TRAINING_ENROLLMENT_CHANGED, "TrainingEnrollment", enrollmentId,
                Map.of("action", request.approve() ? "APPROVED" : "REJECTED"));
        notifyEmployees(NotificationType.TRAINING_UPDATED, "request-decided:" + e.getId() + ":" + e.getDecidedAt(), List.of(e.getEmployeeId()),
                request.approve() ? "Training Request Approved" : "Training Request Declined",
                course.getTitle() + (request.approve() ? ": you have a place" + startText(course) + "." : ": your request was not approved."), course.getId());
        return view(e, course, employeeNames(List.of(e.getEmployeeId())));
    }

    @Transactional
    public EnrollmentView recordAttendance(UserPrincipal principal, UUID enrollmentId, AttendanceRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        TrainingEnrollmentEntity e = requireEnrollment(access, enrollmentId);
        if (!TAKING_PLACE.contains(e.getStatus())) {
            throw new ApiException(409, "Attendance can only be recorded for participants");
        }
        e.setHoursAttended(request.hoursAttended().setScale(2, RoundingMode.HALF_UP));
        enrollmentRepository.save(e);
        audit.log(access.userId(), AuditAction.HR_TRAINING_RESULT_RECORDED, "TrainingEnrollment", enrollmentId,
                Map.of("action", "ATTENDANCE", "hours", e.getHoursAttended().toPlainString()));
        TrainingCourseEntity course = courseRepository.findById(e.getCourseId()).orElseThrow();
        return view(e, course, employeeNames(List.of(e.getEmployeeId())));
    }

    /** Completion, failure or an incomplete result, with an optional assessment score. Completion sets the certificate expiry. */
    @Transactional
    public EnrollmentView recordResult(UserPrincipal principal, UUID enrollmentId, ResultRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        TrainingEnrollmentEntity e = requireEnrollment(access, enrollmentId);
        if (!TAKING_PLACE.contains(e.getStatus())) {
            throw new ApiException(409, "Results can only be recorded for participants");
        }
        if (!TOOK_PART.contains(request.status())) {
            throw new ApiException(400, "The result must be completed, failed or incomplete");
        }
        TrainingCourseEntity course = courseRepository.findById(e.getCourseId()).orElseThrow();
        LocalDate completedOn = request.completedOn() != null ? request.completedOn()
                : (course.getEndDate() != null ? course.getEndDate() : LocalDate.now(zone));
        if (completedOn.isAfter(LocalDate.now(zone))) {
            throw new ApiException(400, "The result date cannot be in the future");
        }
        e.setStatus(request.status());
        e.setCompletedOn(completedOn);
        e.setAssessmentScore(request.assessmentScore());
        e.setResultNote(blankToNull(request.note()));
        if (request.status() == EnrollmentStatus.COMPLETED) {
            e.setCertificateExpiresOn(request.certificateExpiresOn() != null ? request.certificateExpiresOn()
                    : course.getCertificateValidMonths() == null ? null : completedOn.plusMonths(course.getCertificateValidMonths()));
            if (e.getHoursAttended() == null) e.setHoursAttended(course.getDurationHours());
        } else {
            e.setCertificateExpiresOn(null);
        }
        enrollmentRepository.save(e);
        audit.log(access.userId(), AuditAction.HR_TRAINING_RESULT_RECORDED, "TrainingEnrollment", enrollmentId,
                Map.of("action", "RESULT", "status", request.status().name()));
        if (request.status() == EnrollmentStatus.COMPLETED) {
            notifyEmployees(NotificationType.TRAINING_UPDATED, "completed", List.of(e.getEmployeeId()), "Training Completed",
                    "Well done: " + course.getTitle() + " is on your training record.", course.getId());
        }
        return view(e, course, employeeNames(List.of(e.getEmployeeId())));
    }

    /** Stores a certificate as the employee's TRAINING_CERTIFICATE document (private HR storage) and links it. */
    @Transactional
    public EnrollmentView uploadCertificate(UserPrincipal principal, UUID enrollmentId, byte[] content, String fileName, LocalDate expiresOn) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        TrainingEnrollmentEntity e = requireEnrollment(access, enrollmentId);
        if (e.getStatus() != EnrollmentStatus.COMPLETED) {
            throw new ApiException(409, "Record the course as completed before adding its certificate");
        }
        TrainingCourseEntity course = courseRepository.findById(e.getCourseId()).orElseThrow();
        LocalDate expiry = expiresOn != null ? expiresOn : e.getCertificateExpiresOn();
        HrDocumentService.DocumentView doc = documentService.store(e.getEmployeeId(), access.userId(),
                new HrDocumentService.UploadRequest(content, fileName, DocumentType.TRAINING_CERTIFICATE,
                        truncate("Certificate: " + course.getTitle(), 160), expiry, null));
        e.setCertificateDocumentId(doc.id());
        e.setCertificateExpiresOn(expiry);
        enrollmentRepository.save(e);
        audit.log(access.userId(), AuditAction.HR_TRAINING_RESULT_RECORDED, "TrainingEnrollment", enrollmentId, Map.of("action", "CERTIFICATE"));
        return view(e, course, employeeNames(List.of(e.getEmployeeId())));
    }

    // ================================================================ employees (self-service)

    /** Courses an employee can ask to join: planned or open, organisation-wide or at their branch. */
    @Transactional(readOnly = true)
    public List<CatalogEntry> catalog(UserPrincipal principal) {
        EmployeeEntity me = employeeRepository.findByUserId(principal.userId()).orElse(null);
        if (me == null) {
            return List.of();
        }
        UUID branch = branchOf(me);
        Map<UUID, TrainingEnrollmentEntity> mine = enrollmentRepository.findByEmployeeIdOrderByCreatedAtDesc(me.getId()).stream()
                .collect(Collectors.toMap(TrainingEnrollmentEntity::getCourseId, Function.identity(), (a, b) -> a));
        Map<UUID, String> branchNames = branchNames();
        return courseRepository.findAllByOrderByStartDateDescTitleAsc().stream()
                .filter(c -> c.getStatus() == CourseStatus.PLANNED || c.getStatus() == CourseStatus.OPEN)
                .filter(c -> c.getBranchId() == null || c.getBranchId().equals(branch))
                .map(c -> {
                    TrainingEnrollmentEntity e = mine.get(c.getId());
                    long taken = enrollmentRepository.countByCourseIdAndStatusIn(c.getId(), TAKING_PLACE);
                    return new CatalogEntry(c.getId(), c.getTitle(), c.getDescription(), c.getCategory(), c.getDelivery(), c.getProvider(),
                            c.getTrainer(), c.getLocation(), c.getStartDate(), c.getEndDate(), c.getDurationHours(), c.getStatus(),
                            c.getPrerequisites(), c.getMaxParticipants() == null ? null : (int) Math.max(0, c.getMaxParticipants() - taken),
                            c.getBranchId() == null ? null : branchNames.get(c.getBranchId()),
                            e == null ? null : e.getStatus(), e == null ? null : e.getId());
                }).toList();
    }

    @Transactional
    public EnrollmentView request(UserPrincipal principal, UUID courseId, RequestRequest request) {
        EmployeeEntity me = requireSelf(principal);
        TrainingCourseEntity course = courseRepository.findById(courseId).orElseThrow(() -> new ApiException(404, "Course not found"));
        if (course.getBranchId() != null && !course.getBranchId().equals(branchOf(me))) {
            throw new ApiException(404, "Course not found");
        }
        if (course.getStatus() != CourseStatus.PLANNED && course.getStatus() != CourseStatus.OPEN) {
            throw new ApiException(409, "This course is not taking requests");
        }
        TrainingEnrollmentEntity e = enrollmentRepository.findByCourseIdAndEmployeeId(courseId, me.getId()).orElse(null);
        if (e != null && e.getStatus() != EnrollmentStatus.WITHDRAWN && e.getStatus() != EnrollmentStatus.REJECTED) {
            throw new ApiException(409, "You already have a request or a place on this course");
        }
        if (e == null) {
            e = new TrainingEnrollmentEntity();
            e.setCourseId(courseId);
            e.setEmployeeId(me.getId());
            e.setCreatedBy(principal.userId());
        }
        e.setBranchId(branchOf(me));
        e.setStatus(EnrollmentStatus.REQUESTED);
        e.setSource(EnrollmentSource.REQUESTED);
        e.setRequestReason(blankToNull(request == null ? null : request.reason()));
        e.setDecidedAt(null);
        e.setDecidedBy(null);
        e.setDecisionNote(null);
        e = enrollmentRepository.save(e);
        audit.log(principal.userId(), AuditAction.HR_TRAINING_ENROLLMENT_CHANGED, "TrainingEnrollment", e.getId(), Map.of("action", "REQUESTED"));
        // the training coordinators who cover this employee's branch decide on the request
        notifications.publish(Notice.of(NotificationType.TRAINING_REQUEST_TO_REVIEW, "training-request:" + e.getId() + ":" + (Instant.now().getEpochSecond() / 60))
                .to(recipients.hr(e.getBranchId(), HrPermission.TRAINING_MANAGE)).actor(principal.userId())
                .title("Training Request to Review")
                .message(me.fullName() + " asked for a place on " + course.getTitle() + startText(course) + ".")
                .action("/hr/training/courses/" + courseId + "?focus=" + e.getId())
                .related("TrainingEnrollment", e.getId()));
        return view(e, course, Map.of(me.getId(), me.fullName()));
    }

    /** An employee withdraws their own request or place before the course has started. */
    @Transactional
    public EnrollmentView withdraw(UserPrincipal principal, UUID enrollmentId) {
        EmployeeEntity me = requireSelf(principal);
        TrainingEnrollmentEntity e = enrollmentRepository.findById(enrollmentId)
                .filter(x -> x.getEmployeeId().equals(me.getId()))
                .orElseThrow(() -> new ApiException(404, "Enrolment not found"));
        TrainingCourseEntity course = courseRepository.findById(e.getCourseId()).orElseThrow();
        boolean started = course.getStatus() == CourseStatus.IN_PROGRESS || course.getStatus() == CourseStatus.COMPLETED;
        if ((e.getStatus() != EnrollmentStatus.REQUESTED && e.getStatus() != EnrollmentStatus.ENROLLED) || (started && e.getStatus() == EnrollmentStatus.ENROLLED)) {
            throw new ApiException(409, "This enrolment can no longer be withdrawn; ask HR");
        }
        e.setStatus(EnrollmentStatus.WITHDRAWN);
        enrollmentRepository.save(e);
        audit.log(principal.userId(), AuditAction.HR_TRAINING_ENROLLMENT_CHANGED, "TrainingEnrollment", enrollmentId, Map.of("action", "WITHDRAWN"));
        return view(e, course, Map.of(me.getId(), me.fullName()));
    }

    @Transactional(readOnly = true)
    public TrainingRecord myRecord(UserPrincipal principal) {
        EmployeeEntity me = employeeRepository.findByUserId(principal.userId()).orElse(null);
        if (me == null) {
            return new TrainingRecord(null, null, List.of(), BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, 0, 0);
        }
        return record(me, false);
    }

    @Transactional(readOnly = true)
    public TrainingRecord employeeRecord(UserPrincipal principal, UUID employeeId) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        EmployeeEntity employee = employeeRepository.findById(employeeId).orElseThrow(() -> new ApiException(404, "Employee not found"));
        access.assertBranch(branchOf(employee));
        return record(employee, true);
    }

    private TrainingRecord record(EmployeeEntity employee, boolean withCost) {
        List<TrainingEnrollmentEntity> rows = enrollmentRepository.findByEmployeeIdOrderByCreatedAtDesc(employee.getId());
        Map<UUID, TrainingCourseEntity> courses = courseRepository.findAllById(rows.stream().map(TrainingEnrollmentEntity::getCourseId).toList())
                .stream().collect(Collectors.toMap(TrainingCourseEntity::getId, Function.identity()));
        Map<UUID, String> names = Map.of(employee.getId(), employee.fullName());
        List<EnrollmentView> views = rows.stream().map(e -> view(e, courses.get(e.getCourseId()), names)).toList();
        BigDecimal hours = rows.stream().map(e -> hoursOf(e, courses.get(e.getCourseId()))).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cost = rows.stream().filter(e -> TOOK_PART.contains(e.getStatus()))
                .map(e -> courses.get(e.getCourseId()).getCostPerParticipant()).reduce(BigDecimal.ZERO, BigDecimal::add);
        LocalDate today = LocalDate.now(zone);
        int completed = (int) rows.stream().filter(e -> e.getStatus() == EnrollmentStatus.COMPLETED).count();
        int ongoing = (int) rows.stream().filter(e -> e.getStatus() == EnrollmentStatus.ENROLLED
                && courses.get(e.getCourseId()).getStatus() == CourseStatus.IN_PROGRESS).count();
        int upcoming = (int) rows.stream().filter(e -> e.getStatus() == EnrollmentStatus.ENROLLED
                && courses.get(e.getCourseId()).getStatus() != CourseStatus.IN_PROGRESS).count();
        int failedOrIncomplete = (int) rows.stream().filter(e -> e.getStatus() == EnrollmentStatus.FAILED || e.getStatus() == EnrollmentStatus.INCOMPLETE).count();
        return new TrainingRecord(employee.getId(), employee.fullName(), views, hours, withCost ? cost : null,
                completed, ongoing, upcoming, failedOrIncomplete);
    }

    // ================================================================ recommendations (from performance reviews)

    /**
     * Turns the training recommendations written in a review's submitted evaluations into open recommendations for HR.
     * Called when a review is finalised; safe to call again (one recommendation per evaluation).
     */
    @Transactional
    public int captureFromReview(UUID reviewId, UUID actorId) {
        ReviewEntity review = reviewRepository.findById(reviewId).orElseThrow();
        int created = 0;
        for (ReviewEvaluationEntity e : evaluationRepository.findByReviewId(reviewId)) {
            if (e.getStatus() != EvaluationStatus.SUBMITTED || e.getTrainingRecommendations() == null || e.getTrainingRecommendations().isBlank()) continue;
            if (recommendationRepository.existsByEvaluationId(e.getId())) continue;
            TrainingRecommendationEntity r = new TrainingRecommendationEntity();
            r.setReviewId(reviewId);
            r.setEvaluationId(e.getId());
            r.setEmployeeId(review.getEmployeeId());
            r.setBranchId(review.getBranchId());
            r.setText(e.getTrainingRecommendations().trim());
            r.setCreatedBy(actorId);
            recommendationRepository.save(r);
            created++;
        }
        return created;
    }

    @Transactional(readOnly = true)
    public List<RecommendationView> recommendations(UserPrincipal principal, RecommendationStatus status) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        List<TrainingRecommendationEntity> rows = (status == null ? recommendationRepository.findAll()
                : recommendationRepository.findByStatusOrderByCreatedAtDesc(status)).stream()
                .filter(r -> access.canSeeBranch(r.getBranchId()))
                .sorted(Comparator.comparing(TrainingRecommendationEntity::getCreatedAt).reversed())
                .toList();
        return recommendationViews(rows);
    }

    /** HR adds a recommendation to a review by hand. */
    @Transactional
    public RecommendationView addRecommendation(UserPrincipal principal, AddRecommendationRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        ReviewEntity review = reviewRepository.findById(request.reviewId()).orElseThrow(() -> new ApiException(404, "Review not found"));
        access.assertBranch(review.getBranchId());
        TrainingRecommendationEntity r = new TrainingRecommendationEntity();
        r.setReviewId(review.getId());
        r.setEmployeeId(review.getEmployeeId());
        r.setBranchId(review.getBranchId());
        r.setText(request.text().trim());
        r.setCreatedBy(access.userId());
        r = recommendationRepository.save(r);
        audit.log(access.userId(), AuditAction.HR_TRAINING_CHANGED, "TrainingRecommendation", r.getId(), Map.of("action", "ADDED"));
        return recommendationViews(List.of(r)).get(0);
    }

    /** Converts a recommendation into a place on a course (traceable through the enrolment's recommendation id). */
    @Transactional
    public RecommendationView assignRecommendation(UserPrincipal principal, UUID id, AssignRecommendationRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        TrainingRecommendationEntity r = requireRecommendation(access, id);
        if (r.getStatus() != RecommendationStatus.OPEN) {
            throw new ApiException(409, "This recommendation has already been dealt with");
        }
        TrainingCourseEntity course = requireCourse(access, request.courseId());
        requireAcceptingPlaces(course);
        String problem = prerequisiteProblem(course, r.getEmployeeId());
        if (problem != null && !Boolean.TRUE.equals(request.overridePrerequisite())) {
            throw new ApiException(409, problem);
        }
        TrainingEnrollmentEntity e = enrollmentRepository.findByCourseIdAndEmployeeId(course.getId(), r.getEmployeeId()).orElse(null);
        if (e != null && TAKING_PLACE.contains(e.getStatus())) {
            throw new ApiException(409, "The employee is already on this course");
        }
        if (!hasPlace(course)) {
            throw new ApiException(409, "The course is full");
        }
        if (e == null) {
            e = new TrainingEnrollmentEntity();
            e.setCourseId(course.getId());
            e.setEmployeeId(r.getEmployeeId());
            e.setCreatedBy(access.userId());
        }
        EmployeeEntity employee = employeeRepository.findById(r.getEmployeeId()).orElseThrow();
        e.setBranchId(branchOf(employee));
        e.setStatus(EnrollmentStatus.ENROLLED);
        e.setSource(EnrollmentSource.RECOMMENDED);
        e.setRecommendationId(r.getId());
        e.setDecidedBy(access.userId());
        e.setDecidedAt(Instant.now());
        enrollmentRepository.save(e);
        r.setStatus(RecommendationStatus.ASSIGNED);
        r.setCourseId(course.getId());
        r.setResolvedBy(access.userId());
        r.setResolvedAt(Instant.now());
        recommendationRepository.save(r);
        audit.log(access.userId(), AuditAction.HR_TRAINING_ENROLLMENT_CHANGED, "TrainingRecommendation", id,
                Map.of("action", "ASSIGNED", "courseId", course.getId().toString()));
        notifyEmployees(NotificationType.TRAINING_ASSIGNED, "assigned", List.of(r.getEmployeeId()), "New Training Assigned",
                "You have been assigned to the " + trainingName(course) + startText(course) + ".", course.getId());
        return recommendationViews(List.of(r)).get(0);
    }

    @Transactional
    public RecommendationView dismissRecommendation(UserPrincipal principal, UUID id) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        TrainingRecommendationEntity r = requireRecommendation(access, id);
        if (r.getStatus() != RecommendationStatus.OPEN) {
            throw new ApiException(409, "This recommendation has already been dealt with");
        }
        r.setStatus(RecommendationStatus.DISMISSED);
        r.setResolvedBy(access.userId());
        r.setResolvedAt(Instant.now());
        recommendationRepository.save(r);
        audit.log(access.userId(), AuditAction.HR_TRAINING_CHANGED, "TrainingRecommendation", id, Map.of("action", "DISMISSED"));
        return recommendationViews(List.of(r)).get(0);
    }

    // ================================================================ dashboard and export

    @Transactional(readOnly = true)
    public Dashboard dashboard(UserPrincipal principal, LocalDate from, LocalDate to, UUID branchId) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        if (branchId != null) access.assertBranch(branchId);
        List<Row> rows = rows(access, from, to, branchId);
        List<Row> tookPart = rows.stream().filter(r -> TOOK_PART.contains(r.e().getStatus())).toList();
        long completed = tookPart.stream().filter(r -> r.e().getStatus() == EnrollmentStatus.COMPLETED).count();
        Set<UUID> trained = tookPart.stream().filter(r -> r.e().getStatus() == EnrollmentStatus.COMPLETED).map(r -> r.e().getEmployeeId()).collect(Collectors.toSet());
        BigDecimal spend = tookPart.stream().map(r -> r.c().getCostPerParticipant()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal hours = rows.stream().map(r -> hoursOf(r.e(), r.c())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal hoursPerEmployee = trained.isEmpty() ? BigDecimal.ZERO : hours.divide(BigDecimal.valueOf(trained.size()), 2, RoundingMode.HALF_UP);
        Map<UUID, EmployeeEntity> employees = employeeRepository.findByIdIn(rows.stream().map(r -> r.e().getEmployeeId()).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(EmployeeEntity::getId, Function.identity()));
        Map<UUID, String> departmentNames = departmentRepository.findAll().stream().collect(Collectors.toMap(DepartmentEntity::getId, DepartmentEntity::getName));
        Map<UUID, String> branchNames = branchNames();
        List<GroupStat> byDepartment = groupStats(rows, r -> {
            EmployeeEntity e = employees.get(r.e().getEmployeeId());
            return e == null || e.getDepartment() == null ? null : e.getDepartment().getId();
        }, departmentNames, "No department");
        List<GroupStat> byBranch = groupStats(rows, r -> r.e().getBranchId(), branchNames, "No branch");
        LocalDate today = LocalDate.now(zone);
        List<CertificateAlert> expiring = rows.stream()
                .filter(r -> r.e().getStatus() == EnrollmentStatus.COMPLETED && r.e().getCertificateExpiresOn() != null
                        && !r.e().getCertificateExpiresOn().isAfter(today.plusDays(EXPIRY_WARNING_DAYS)))
                .sorted(Comparator.comparing(r -> r.e().getCertificateExpiresOn()))
                .map(r -> new CertificateAlert(r.e().getId(), r.e().getEmployeeId(), nameOf(employees.get(r.e().getEmployeeId())), r.c().getTitle(),
                        r.e().getCertificateExpiresOn(), r.e().getCertificateExpiresOn().isBefore(today)))
                .toList();
        List<CertificateAlert> incomplete = rows.stream()
                .filter(r -> r.e().getStatus() == EnrollmentStatus.FAILED || r.e().getStatus() == EnrollmentStatus.INCOMPLETE)
                .map(r -> new CertificateAlert(r.e().getId(), r.e().getEmployeeId(), nameOf(employees.get(r.e().getEmployeeId())), r.c().getTitle(),
                        r.e().getCompletedOn(), false))
                .toList();
        long pendingRequests = rows.stream().filter(r -> r.e().getStatus() == EnrollmentStatus.REQUESTED).count();
        long openRecommendations = recommendationRepository.findByStatusOrderByCreatedAtDesc(RecommendationStatus.OPEN).stream()
                .filter(r -> access.canSeeBranch(r.getBranchId()) && (branchId == null || branchId.equals(r.getBranchId()))).count();
        return new Dashboard(trained.size(), tookPart.size(), completed, rate(completed, tookPart.size()), spend, hours, hoursPerEmployee,
                pendingRequests, openRecommendations, byDepartment, byBranch, expiring, incomplete);
    }

    @Transactional(readOnly = true)
    public byte[] export(UserPrincipal principal, LocalDate from, LocalDate to, UUID branchId) {
        HrAccess access = accessService.require(principal, HrPermission.TRAINING_MANAGE);
        if (branchId != null) access.assertBranch(branchId);
        List<Row> rows = rows(access, from, to, branchId);
        Map<UUID, EmployeeEntity> employees = employeeRepository.findByIdIn(rows.stream().map(r -> r.e().getEmployeeId()).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(EmployeeEntity::getId, Function.identity()));
        Map<UUID, String> branchNames = branchNames();
        StringBuilder csv = new StringBuilder("Employee number,Employee,Branch,Course,Category,Delivery,Start,End,Status,Source,Hours,Cost,Score,Completed on,Certificate expires\n");
        for (Row r : rows) {
            EmployeeEntity e = employees.get(r.e().getEmployeeId());
            csv.append(String.join(",", cell(e == null ? null : e.getEmployeeNumber()), cell(nameOf(e)),
                    cell(r.e().getBranchId() == null ? null : branchNames.get(r.e().getBranchId())), cell(r.c().getTitle()), cell(r.c().getCategory()),
                    r.c().getDelivery().name(), str(r.c().getStartDate()), str(r.c().getEndDate()), r.e().getStatus().name(), r.e().getSource().name(),
                    hoursOf(r.e(), r.c()).toPlainString(), TOOK_PART.contains(r.e().getStatus()) ? r.c().getCostPerParticipant().toPlainString() : "0.00",
                    r.e().getAssessmentScore() == null ? "" : r.e().getAssessmentScore().toPlainString(), str(r.e().getCompletedOn()),
                    str(r.e().getCertificateExpiresOn()))).append('\n');
        }
        audit.log(access.userId(), AuditAction.HR_TRAINING_CHANGED, "TrainingReport", null, Map.of("action", "EXPORTED", "rows", rows.size()));
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private record Row(TrainingEnrollmentEntity e, TrainingCourseEntity c) {}

    /** Enrolments in scope, for courses that overlap [from, to] (by start date; undated courses always count). */
    private List<Row> rows(HrAccess access, LocalDate from, LocalDate to, UUID branchId) {
        Map<UUID, TrainingCourseEntity> courses = courseRepository.findAll().stream()
                .filter(c -> from == null || c.getStartDate() == null || !c.getStartDate().isBefore(from) || (c.getEndDate() != null && !c.getEndDate().isBefore(from)))
                .filter(c -> to == null || c.getStartDate() == null || !c.getStartDate().isAfter(to))
                .collect(Collectors.toMap(TrainingCourseEntity::getId, Function.identity()));
        return enrollmentRepository.findByCourseIdIn(courses.keySet()).stream()
                .filter(e -> access.canSeeBranch(e.getBranchId()))
                .filter(e -> branchId == null || branchId.equals(e.getBranchId()))
                .map(e -> new Row(e, courses.get(e.getCourseId())))
                .toList();
    }

    private List<GroupStat> groupStats(List<Row> rows, Function<Row, UUID> key, Map<UUID, String> names, String fallback) {
        Map<Optional<UUID>, List<Row>> groups = rows.stream().collect(Collectors.groupingBy(r -> Optional.ofNullable(key.apply(r))));
        return groups.entrySet().stream().map(g -> {
            List<Row> took = g.getValue().stream().filter(r -> TOOK_PART.contains(r.e().getStatus())).toList();
            long done = took.stream().filter(r -> r.e().getStatus() == EnrollmentStatus.COMPLETED).count();
            BigDecimal spend = took.stream().map(r -> r.c().getCostPerParticipant()).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal hours = g.getValue().stream().map(r -> hoursOf(r.e(), r.c())).reduce(BigDecimal.ZERO, BigDecimal::add);
            long people = took.stream().filter(r -> r.e().getStatus() == EnrollmentStatus.COMPLETED).map(r -> r.e().getEmployeeId()).distinct().count();
            return new GroupStat(g.getKey().orElse(null), g.getKey().map(names::get).orElse(fallback), people, took.size(), done, rate(done, took.size()), hours, spend);
        }).sorted(Comparator.comparing(GroupStat::name, Comparator.nullsLast(String::compareTo))).toList();
    }

    private static BigDecimal rate(long done, long of) {
        return of == 0 ? null : BigDecimal.valueOf(done * 100.0 / of).setScale(1, RoundingMode.HALF_UP);
    }

    // ================================================================ helpers

    static BigDecimal hoursOf(TrainingEnrollmentEntity e, TrainingCourseEntity c) {
        if (e.getHoursAttended() != null && TAKING_PLACE.contains(e.getStatus())) return e.getHoursAttended();
        return e.getStatus() == EnrollmentStatus.COMPLETED ? c.getDurationHours() : BigDecimal.ZERO;
    }

    private void requireAcceptingPlaces(TrainingCourseEntity course) {
        if (course.getStatus() == CourseStatus.CANCELLED || course.getStatus() == CourseStatus.COMPLETED) {
            throw new ApiException(409, "This course is " + course.getStatus().name().toLowerCase(Locale.ROOT));
        }
    }

    private boolean hasPlace(TrainingCourseEntity course) {
        return course.getMaxParticipants() == null
                || enrollmentRepository.countByCourseIdAndStatusIn(course.getId(), TAKING_PLACE) < course.getMaxParticipants();
    }

    /** Null when the employee meets the course's prerequisite course (if any). */
    private String prerequisiteProblem(TrainingCourseEntity course, UUID employeeId) {
        if (course.getPrerequisiteCourseId() == null) return null;
        if (enrollmentRepository.existsByCourseIdAndEmployeeIdAndStatus(course.getPrerequisiteCourseId(), employeeId, EnrollmentStatus.COMPLETED)) return null;
        String title = courseRepository.findById(course.getPrerequisiteCourseId()).map(TrainingCourseEntity::getTitle).orElse("the prerequisite course");
        return "must first complete " + title;
    }

    private List<EmployeeEntity> resolveEmployees(HrAccess access, List<UUID> employeeIds, List<UUID> departmentIds, List<UUID> branchIds) {
        Set<UUID> ids = employeeIds == null ? Set.of() : new HashSet<>(employeeIds);
        Set<UUID> departments = departmentIds == null ? Set.of() : new HashSet<>(departmentIds);
        Set<UUID> branches = branchIds == null ? Set.of() : new HashSet<>(branchIds);
        if (ids.isEmpty() && departments.isEmpty() && branches.isEmpty()) {
            throw new ApiException(400, "Choose employees, departments or branches");
        }
        branches.forEach(access::assertBranch);
        LinkedHashSet<EmployeeEntity> chosen = new LinkedHashSet<>();
        if (!ids.isEmpty()) {
            List<EmployeeEntity> named = employeeRepository.findByIdIn(ids);
            if (named.size() != ids.size()) throw new ApiException(404, "Employee not found");
            named.forEach(e -> access.assertBranch(branchOf(e)));
            chosen.addAll(named);
        }
        if (!departments.isEmpty() || !branches.isEmpty()) {
            for (EmployeeEntity e : employeeRepository.findAll()) {
                boolean inDepartment = e.getDepartment() != null && departments.contains(e.getDepartment().getId());
                boolean inBranch = branchOf(e) != null && branches.contains(branchOf(e));
                if ((inDepartment || inBranch) && access.canSeeBranch(branchOf(e))) chosen.add(e);
            }
        }
        return chosen.stream().filter(e -> e.getEmploymentStatus() == EmploymentStatus.ACTIVE || e.getEmploymentStatus() == EmploymentStatus.ON_LEAVE).toList();
    }

    private TrainingCourseEntity requireCourse(HrAccess access, UUID id) {
        TrainingCourseEntity c = courseRepository.findById(id).orElseThrow(() -> new ApiException(404, "Course not found"));
        if (c.getBranchId() != null && !access.canSeeBranch(c.getBranchId())) throw new ApiException(404, "Course not found");
        return c;
    }

    private TrainingEnrollmentEntity requireEnrollment(HrAccess access, UUID id) {
        TrainingEnrollmentEntity e = enrollmentRepository.findById(id).orElseThrow(() -> new ApiException(404, "Enrolment not found"));
        if (!access.canSeeBranch(e.getBranchId())) throw new ApiException(404, "Enrolment not found");
        return e;
    }

    private TrainingRecommendationEntity requireRecommendation(HrAccess access, UUID id) {
        TrainingRecommendationEntity r = recommendationRepository.findById(id).orElseThrow(() -> new ApiException(404, "Recommendation not found"));
        if (!access.canSeeBranch(r.getBranchId())) throw new ApiException(404, "Recommendation not found");
        return r;
    }

    private EmployeeEntity requireSelf(UserPrincipal principal) {
        return employeeRepository.findByUserId(principal.userId())
                .orElseThrow(() -> new ApiException(403, "Your login is not linked to an employee record"));
    }

    /** Employees with a login hear about the course on their own training page; others are skipped. */
    private void notifyEmployees(NotificationType type, String event, Collection<UUID> employeeIds, String title, String body, UUID courseId) {
        List<UUID> users = employeeRepository.findByIdIn(new HashSet<>(employeeIds)).stream().map(EmployeeEntity::getUserId).filter(Objects::nonNull).distinct().toList();
        if (!users.isEmpty()) {
            notifications.publish(Notice.of(type, "training:" + courseId + ":" + event)
                    .to(users).title(title).message(body)
                    .action("/hr/my-training?focus=" + courseId)
                    .related("TrainingCourse", courseId));
        }
    }

    /** "Food Safety Training" stays as it is; "Food Safety" reads "Food Safety training". */
    private static String trainingName(TrainingCourseEntity c) {
        String title = c.getTitle().trim();
        return title.toLowerCase(java.util.Locale.ENGLISH).endsWith("training") ? title : title + " training";
    }

    private static String startText(TrainingCourseEntity c) {
        return c.getStartDate() == null ? "" : " scheduled for " + c.getStartDate().format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.ENGLISH));
    }

    private Map<UUID, String> branchNames() {
        return branchRepository.findAll().stream().collect(Collectors.toMap(BranchEntity::getId, BranchEntity::getName));
    }

    private Map<UUID, String> employeeNames(Collection<UUID> ids) {
        return employeeRepository.findByIdIn(new HashSet<>(ids)).stream().collect(Collectors.toMap(EmployeeEntity::getId, EmployeeEntity::fullName));
    }

    private static UUID branchOf(EmployeeEntity e) {
        return e.getPrimaryBranch() == null ? null : e.getPrimaryBranch().getId();
    }

    private static String nameOf(EmployeeEntity e) {
        return e == null ? "Unknown" : e.fullName();
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static String truncate(String v, int max) {
        return v.length() <= max ? v : v.substring(0, max);
    }

    private static String str(Object v) {
        return v == null ? "" : v.toString();
    }

    private static String cell(String v) {
        if (v == null) return "";
        String s = v;
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private CourseSummary summary(TrainingCourseEntity c, List<TrainingEnrollmentEntity> enrollments, Map<UUID, String> branchNames) {
        long taken = enrollments.stream().filter(e -> TAKING_PLACE.contains(e.getStatus())).count();
        long requested = enrollments.stream().filter(e -> e.getStatus() == EnrollmentStatus.REQUESTED).count();
        long completed = enrollments.stream().filter(e -> e.getStatus() == EnrollmentStatus.COMPLETED).count();
        return new CourseSummary(c.getId(), c.getTitle(), c.getCategory(), c.getDelivery(), c.getProvider(), c.getTrainer(), c.getLocation(),
                c.getStartDate(), c.getEndDate(), c.getDurationHours(), c.getCostPerParticipant(), c.getMaxParticipants(), c.getStatus(),
                c.getBranchId(), c.getBranchId() == null ? null : branchNames.get(c.getBranchId()), (int) taken, (int) requested, (int) completed);
    }

    private CourseDetail detail(HrAccess access, TrainingCourseEntity c) {
        List<TrainingEnrollmentEntity> enrollments = enrollmentRepository.findByCourseId(c.getId()).stream()
                .filter(e -> access.canSeeBranch(e.getBranchId())).toList();
        Map<UUID, String> names = employeeNames(enrollments.stream().map(TrainingEnrollmentEntity::getEmployeeId).toList());
        String prerequisiteTitle = c.getPrerequisiteCourseId() == null ? null
                : courseRepository.findById(c.getPrerequisiteCourseId()).map(TrainingCourseEntity::getTitle).orElse(null);
        return new CourseDetail(summary(c, enrollmentRepository.findByCourseId(c.getId()), branchNames()), c.getDescription(), c.getPrerequisites(),
                c.getPrerequisiteCourseId(), prerequisiteTitle, c.getCertificateValidMonths(),
                enrollments.stream().map(e -> view(e, c, names)).sorted(Comparator.comparing(EnrollmentView::employeeName)).toList());
    }

    private EnrollmentView view(TrainingEnrollmentEntity e, TrainingCourseEntity c, Map<UUID, String> names) {
        return new EnrollmentView(e.getId(), e.getCourseId(), c.getTitle(), c.getStatus(), c.getStartDate(), c.getEndDate(),
                e.getEmployeeId(), names.getOrDefault(e.getEmployeeId(), "Unknown"), e.getStatus(), e.getSource(), e.getRecommendationId(),
                e.getRequestReason(), e.getDecisionNote(), e.getHoursAttended(), hoursOf(e, c), e.getCompletedOn(), e.getAssessmentScore(),
                e.getResultNote(), e.getCertificateDocumentId(), e.getCertificateExpiresOn(), e.getCreatedAt());
    }

    private List<RecommendationView> recommendationViews(List<TrainingRecommendationEntity> rows) {
        Map<UUID, String> names = employeeNames(rows.stream().map(TrainingRecommendationEntity::getEmployeeId).toList());
        Map<UUID, String> courseTitles = courseRepository.findAllById(rows.stream().map(TrainingRecommendationEntity::getCourseId).filter(Objects::nonNull).toList())
                .stream().collect(Collectors.toMap(TrainingCourseEntity::getId, TrainingCourseEntity::getTitle));
        return rows.stream().map(r -> new RecommendationView(r.getId(), r.getReviewId(), r.getEmployeeId(), names.getOrDefault(r.getEmployeeId(), "Unknown"),
                r.getText(), r.getStatus(), r.getCourseId(), r.getCourseId() == null ? null : courseTitles.get(r.getCourseId()), r.getCreatedAt(), r.getResolvedAt()))
                .toList();
    }

    // ================================================================ DTOs

    public record CourseRequest(@NotBlank @Size(max = 160) String title, @Size(max = 10000) String description,
                                @Size(max = 60) String category, CourseDelivery delivery, @Size(max = 160) String provider,
                                @Size(max = 160) String trainer, @Size(max = 255) String location, LocalDate startDate, LocalDate endDate,
                                @DecimalMin("0") @DecimalMax("10000") BigDecimal durationHours,
                                @DecimalMin("0") @DecimalMax("1000000") BigDecimal costPerParticipant,
                                @Min(1) @Max(10000) Integer maxParticipants, @Size(max = 4000) String prerequisites,
                                UUID prerequisiteCourseId, @Min(1) @Max(240) Integer certificateValidMonths, UUID branchId) {}

    public record StatusRequest(@NotNull CourseStatus status) {}

    public record EnrollRequest(@Size(max = 500) List<UUID> employeeIds, @Size(max = 50) List<UUID> departmentIds,
                                @Size(max = 50) List<UUID> branchIds, Boolean overridePrerequisite) {}

    public record DecisionRequest(boolean approve, @Size(max = 1000) String note, Boolean overridePrerequisite) {}

    public record AttendanceRequest(@NotNull @DecimalMin("0") @DecimalMax("10000") BigDecimal hoursAttended) {}

    public record ResultRequest(@NotNull EnrollmentStatus status, LocalDate completedOn,
                                @DecimalMin("0") @DecimalMax("1000") BigDecimal assessmentScore, LocalDate certificateExpiresOn,
                                @Size(max = 1000) String note) {}

    public record RequestRequest(@Size(max = 1000) String reason) {}

    public record AddRecommendationRequest(@NotNull UUID reviewId, @NotBlank @Size(max = 4000) String text) {}

    public record AssignRecommendationRequest(@NotNull UUID courseId, Boolean overridePrerequisite) {}

    public record CourseSummary(UUID id, String title, String category, CourseDelivery delivery, String provider, String trainer,
                                String location, LocalDate startDate, LocalDate endDate, BigDecimal durationHours, BigDecimal costPerParticipant,
                                Integer maxParticipants, CourseStatus status, UUID branchId, String branchName,
                                int participants, int pendingRequests, int completed) {}

    public record CourseDetail(CourseSummary course, String description, String prerequisites, UUID prerequisiteCourseId,
                               String prerequisiteCourseTitle, Integer certificateValidMonths, List<EnrollmentView> enrollments) {}

    public record EnrollmentView(UUID id, UUID courseId, String courseTitle, CourseStatus courseStatus, LocalDate startDate, LocalDate endDate,
                                 UUID employeeId, String employeeName, EnrollmentStatus status, EnrollmentSource source, UUID recommendationId,
                                 String requestReason, String decisionNote, BigDecimal hoursAttended, BigDecimal trainingHours,
                                 LocalDate completedOn, BigDecimal assessmentScore, String resultNote, UUID certificateDocumentId,
                                 LocalDate certificateExpiresOn, Instant createdAt) {}

    public record EnrollResult(int added, List<String> skipped, CourseDetail course) {}

    public record CatalogEntry(UUID id, String title, String description, String category, CourseDelivery delivery, String provider,
                               String trainer, String location, LocalDate startDate, LocalDate endDate, BigDecimal durationHours,
                               CourseStatus status, String prerequisites, Integer placesLeft, String branchName,
                               EnrollmentStatus myStatus, UUID myEnrollmentId) {}

    /** {@code totalCost} is null on the employee's own view. */
    public record TrainingRecord(UUID employeeId, String employeeName, List<EnrollmentView> enrollments, BigDecimal totalHours,
                                 BigDecimal totalCost, int completed, int ongoing, int upcoming, int failedOrIncomplete) {}

    public record RecommendationView(UUID id, UUID reviewId, UUID employeeId, String employeeName, String text, RecommendationStatus status,
                                     UUID courseId, String courseTitle, Instant createdAt, Instant resolvedAt) {}

    public record GroupStat(UUID id, String name, long employeesTrained, long participations, long completed, BigDecimal completionRate,
                            BigDecimal hours, BigDecimal expenditure) {}

    public record CertificateAlert(UUID enrollmentId, UUID employeeId, String employeeName, String courseTitle, LocalDate date, boolean expired) {}

    public record Dashboard(long employeesTrained, long participations, long completed, BigDecimal completionRate, BigDecimal expenditure,
                            BigDecimal totalHours, BigDecimal hoursPerTrainedEmployee, long pendingRequests, long openRecommendations,
                            List<GroupStat> byDepartment, List<GroupStat> byBranch, List<CertificateAlert> expiringCertificates,
                            List<CertificateAlert> failedOrIncomplete) {}
}
