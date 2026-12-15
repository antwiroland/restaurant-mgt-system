package com.restaurantmanager.core.hr.performance;

import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.access.HrAccessService;
import com.restaurantmanager.core.hr.access.HrAccessService.HrAccess;
import com.restaurantmanager.core.hr.access.HrPermission;
import com.restaurantmanager.core.hr.common.HrAuditService;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.hr.employee.EmployeeRepository;
import com.restaurantmanager.core.hr.employee.EmploymentStatus;
import com.restaurantmanager.core.hr.org.DepartmentEntity;
import com.restaurantmanager.core.hr.org.DepartmentRepository;
import com.restaurantmanager.core.notification.center.Notice;
import com.restaurantmanager.core.notification.center.NotificationCenter;
import com.restaurantmanager.core.notification.center.NotificationType;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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
 * Performance reviews (HR phase 10).
 *
 * <p>Who can do what:
 * <ul>
 *   <li>{@code hr.performance.manage}: templates, cycles, participants, evaluator assignment, finalising, releasing,
 *       history, dashboard and export, limited to the branches the user can see.</li>
 *   <li>An assigned evaluator (manager, supervisor or peer): only their own evaluations, while the cycle is open.</li>
 *   <li>The employee: their own self-assessment, and their reviews once released (peer evaluators stay anonymous).</li>
 * </ul>
 */
@Service
public class PerformanceService {
    private final ReviewTemplateRepository templateRepository;
    private final ReviewCriterionRepository criterionRepository;
    private final ReviewCycleRepository cycleRepository;
    private final ReviewRepository reviewRepository;
    private final ReviewEvaluationRepository evaluationRepository;
    private final ReviewRatingRepository ratingRepository;
    private final EmployeeRepository employeeRepository;
    private final DepartmentRepository departmentRepository;
    private final BranchRepository branchRepository;
    private final UserRepository userRepository;
    private final HrAccessService accessService;
    private final HrAuditService audit;
    private final NotificationCenter notifications;
    private final com.restaurantmanager.core.hr.training.TrainingService training;
    private final ZoneId zone;

    public PerformanceService(ReviewTemplateRepository templateRepository, ReviewCriterionRepository criterionRepository,
                              ReviewCycleRepository cycleRepository, ReviewRepository reviewRepository,
                              ReviewEvaluationRepository evaluationRepository, ReviewRatingRepository ratingRepository,
                              EmployeeRepository employeeRepository, DepartmentRepository departmentRepository,
                              BranchRepository branchRepository, UserRepository userRepository, HrAccessService accessService,
                              HrAuditService audit, NotificationCenter notifications,
                              @org.springframework.context.annotation.Lazy com.restaurantmanager.core.hr.training.TrainingService training,
                              @Value("${app.timezone:Africa/Accra}") String timeZone) {
        this.templateRepository = templateRepository;
        this.criterionRepository = criterionRepository;
        this.cycleRepository = cycleRepository;
        this.reviewRepository = reviewRepository;
        this.evaluationRepository = evaluationRepository;
        this.ratingRepository = ratingRepository;
        this.employeeRepository = employeeRepository;
        this.departmentRepository = departmentRepository;
        this.branchRepository = branchRepository;
        this.userRepository = userRepository;
        this.accessService = accessService;
        this.audit = audit;
        this.notifications = notifications;
        this.training = training;
        this.zone = ZoneId.of(timeZone);
    }

    // ================================================================ templates

    @Transactional(readOnly = true)
    public List<TemplateView> templates(UserPrincipal principal) {
        accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        List<ReviewTemplateEntity> rows = templateRepository.findAllByOrderByNameAsc();
        Map<UUID, List<ReviewCriterionEntity>> criteria = criterionRepository.findByTemplateIdIn(rows.stream().map(ReviewTemplateEntity::getId).toList())
                .stream().collect(Collectors.groupingBy(ReviewCriterionEntity::getTemplateId));
        return rows.stream().map(t -> templateView(t, criteria.getOrDefault(t.getId(), List.of()))).toList();
    }

    @Transactional
    public TemplateView createTemplate(UserPrincipal principal, TemplateRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        validateTemplate(request);
        ReviewTemplateEntity template = new ReviewTemplateEntity();
        applyTemplate(template, request);
        template.setCreatedBy(access.userId());
        template = templateRepository.save(template);
        List<ReviewCriterionEntity> criteria = saveCriteria(template.getId(), request.criteria());
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "ReviewTemplate", template.getId(), Map.of("action", "TEMPLATE_CREATED"));
        return templateView(template, criteria);
    }

    @Transactional
    public TemplateView updateTemplate(UserPrincipal principal, UUID id, TemplateRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        validateTemplate(request);
        ReviewTemplateEntity template = templateRepository.findById(id).orElseThrow(() -> new ApiException(404, "Template not found"));
        if (cycleRepository.existsByTemplateId(id)) {
            // Criteria and scale are fixed once a cycle uses them; only name, description and active can change.
            boolean structural = request.scaleMin() != template.getScaleMin() || request.scaleMax() != template.getScaleMax()
                    || !sameCriteria(criterionRepository.findByTemplateIdOrderBySortOrderAsc(id), request.criteria());
            if (structural) {
                throw new ApiException(409, "This template is used by a review cycle. Copy it to change its criteria or scale");
            }
            template.setName(request.name().trim());
            template.setDescription(blankToNull(request.description()));
            template.setActive(request.active() == null || request.active());
            templateRepository.save(template);
            return templateView(template, criterionRepository.findByTemplateIdOrderBySortOrderAsc(id));
        }
        applyTemplate(template, request);
        templateRepository.save(template);
        criterionRepository.deleteByTemplateId(id);
        criterionRepository.flush();
        List<ReviewCriterionEntity> criteria = saveCriteria(id, request.criteria());
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "ReviewTemplate", id, Map.of("action", "TEMPLATE_UPDATED"));
        return templateView(template, criteria);
    }

    private static boolean sameCriteria(List<ReviewCriterionEntity> existing, List<CriterionRequest> requested) {
        if (existing.size() != requested.size()) return false;
        for (int i = 0; i < existing.size(); i++) {
            ReviewCriterionEntity e = existing.get(i);
            CriterionRequest r = requested.get(i);
            if (!e.getName().equals(r.name().trim()) || e.getWeight().compareTo(r.weight()) != 0) return false;
        }
        return true;
    }

    private void validateTemplate(TemplateRequest request) {
        if (request.scaleMax() <= request.scaleMin() || request.scaleMin() < 0 || request.scaleMax() > 10) {
            throw new ApiException(400, "The rating scale must run upwards, between 0 and 10 (for example 1 to 5)");
        }
        Set<String> names = new HashSet<>();
        for (CriterionRequest c : request.criteria()) {
            if (!names.add(c.name().trim().toLowerCase(Locale.ROOT))) {
                throw new ApiException(400, "Criterion names must be different: " + c.name().trim());
            }
        }
    }

    private void applyTemplate(ReviewTemplateEntity template, TemplateRequest request) {
        template.setName(request.name().trim());
        template.setDescription(blankToNull(request.description()));
        template.setScaleMin(request.scaleMin());
        template.setScaleMax(request.scaleMax());
        template.setActive(request.active() == null || request.active());
    }

    private List<ReviewCriterionEntity> saveCriteria(UUID templateId, List<CriterionRequest> requests) {
        List<ReviewCriterionEntity> saved = new ArrayList<>();
        int order = 0;
        for (CriterionRequest r : requests) {
            ReviewCriterionEntity c = new ReviewCriterionEntity();
            c.setTemplateId(templateId);
            c.setName(r.name().trim());
            c.setDescription(blankToNull(r.description()));
            c.setWeight(r.weight().setScale(2, RoundingMode.HALF_UP));
            c.setSortOrder(order++);
            saved.add(criterionRepository.save(c));
        }
        return saved;
    }

    // ================================================================ cycles

    @Transactional(readOnly = true)
    public List<CycleSummary> cycles(UserPrincipal principal) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        List<ReviewCycleEntity> cycles = cycleRepository.findAllByOrderByPeriodEndDescCreatedAtDesc();
        Map<UUID, List<ReviewEntity>> reviews = reviewRepository.findByCycleIdIn(cycles.stream().map(ReviewCycleEntity::getId).toList())
                .stream().filter(r -> access.canSeeBranch(r.getBranchId()))
                .collect(Collectors.groupingBy(ReviewEntity::getCycleId));
        Map<UUID, String> templateNames = templateRepository.findAll().stream()
                .collect(Collectors.toMap(ReviewTemplateEntity::getId, ReviewTemplateEntity::getName));
        return cycles.stream().map(c -> cycleSummary(c, templateNames.get(c.getTemplateId()), reviews.getOrDefault(c.getId(), List.of()))).toList();
    }

    @Transactional
    public CycleDetail createCycle(UserPrincipal principal, CycleRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewTemplateEntity template = templateRepository.findById(request.templateId())
                .orElseThrow(() -> new ApiException(404, "Template not found"));
        if (!template.isActive()) {
            throw new ApiException(400, "This template is archived");
        }
        if (criterionRepository.findByTemplateIdOrderBySortOrderAsc(template.getId()).isEmpty()) {
            throw new ApiException(400, "The template has no criteria");
        }
        ReviewCycleEntity cycle = new ReviewCycleEntity();
        applyCycle(cycle, request);
        cycle.setTemplateId(template.getId());
        cycle.setCreatedBy(access.userId());
        cycle = cycleRepository.save(cycle);
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "ReviewCycle", cycle.getId(), Map.of("action", "CYCLE_CREATED"));
        return cycleDetail(access, cycle);
    }

    @Transactional
    public CycleDetail updateCycle(UserPrincipal principal, UUID id, CycleRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewCycleEntity cycle = requireCycle(id);
        if (cycle.getStatus() == CycleStatus.CLOSED) {
            throw new ApiException(409, "This cycle is closed");
        }
        if (cycle.getStatus() == CycleStatus.OPEN && !request.templateId().equals(cycle.getTemplateId())) {
            throw new ApiException(409, "The template cannot change once the cycle is open");
        }
        applyCycle(cycle, request);
        cycle.setTemplateId(request.templateId());
        cycleRepository.save(cycle);
        // Deadlines follow the cycle for evaluations not yet submitted.
        for (ReviewEntity review : reviewRepository.findByCycleId(id)) {
            for (ReviewEvaluationEntity e : evaluationRepository.findByReviewId(review.getId())) {
                if (e.getStatus() == EvaluationStatus.PENDING) {
                    e.setDueDate(dueFor(cycle, e.getKind()));
                    evaluationRepository.save(e);
                }
            }
        }
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "ReviewCycle", id, Map.of("action", "CYCLE_UPDATED"));
        return cycleDetail(access, cycle);
    }

    private void applyCycle(ReviewCycleEntity cycle, CycleRequest r) {
        if (r.periodEnd().isBefore(r.periodStart())) {
            throw new ApiException(400, "The review period must end on or after its start");
        }
        if (r.selfDue() != null && r.selfDue().isAfter(r.reviewDue())) {
            throw new ApiException(400, "Self-assessments must be due on or before the review deadline");
        }
        cycle.setName(r.name().trim());
        cycle.setPeriodStart(r.periodStart());
        cycle.setPeriodEnd(r.periodEnd());
        cycle.setSelfDue(r.selfDue());
        cycle.setReviewDue(r.reviewDue());
        cycle.setSelfAssessment(r.selfAssessment() == null || r.selfAssessment());
        cycle.setPeerReviews(Boolean.TRUE.equals(r.peerReviews()));
    }

    @Transactional(readOnly = true)
    public CycleDetail cycle(UserPrincipal principal, UUID id) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        return cycleDetail(access, requireCycle(id));
    }

    /**
     * Adds employees to a cycle, picked one by one, by department or by branch (only active and on-leave employees in
     * branches the user can see). Each gets a manager evaluation (their reporting manager, when that person has a login)
     * and, when the cycle asks for it, a self-assessment (when they have a login).
     */
    @Transactional
    public CycleDetail addParticipants(UserPrincipal principal, UUID cycleId, ParticipantsRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewCycleEntity cycle = requireCycle(cycleId);
        if (cycle.getStatus() == CycleStatus.CLOSED) {
            throw new ApiException(409, "This cycle is closed");
        }
        Set<UUID> employeeIds = request.employeeIds() == null ? Set.of() : new HashSet<>(request.employeeIds());
        Set<UUID> departmentIds = request.departmentIds() == null ? Set.of() : new HashSet<>(request.departmentIds());
        Set<UUID> branchIds = request.branchIds() == null ? Set.of() : new HashSet<>(request.branchIds());
        if (employeeIds.isEmpty() && departmentIds.isEmpty() && branchIds.isEmpty()) {
            throw new ApiException(400, "Choose employees, departments or branches");
        }
        branchIds.forEach(access::assertBranch);
        List<EmployeeEntity> chosen = new ArrayList<>();
        if (!employeeIds.isEmpty()) {
            List<EmployeeEntity> named = employeeRepository.findByIdIn(employeeIds);
            if (named.size() != employeeIds.size()) {
                throw new ApiException(404, "Employee not found");
            }
            for (EmployeeEntity e : named) {
                access.assertBranch(branchOf(e));
            }
            chosen.addAll(named);
        }
        if (!departmentIds.isEmpty() || !branchIds.isEmpty()) {
            for (EmployeeEntity e : employeeRepository.findAll()) {
                boolean inDepartment = e.getDepartment() != null && departmentIds.contains(e.getDepartment().getId());
                boolean inBranch = branchOf(e) != null && branchIds.contains(branchOf(e));
                if ((inDepartment || inBranch) && access.canSeeBranch(branchOf(e))) {
                    chosen.add(e);
                }
            }
        }
        int added = 0;
        List<UUID> notify = new ArrayList<>();
        for (EmployeeEntity employee : new LinkedHashSet<>(chosen)) {
            if (employee.getEmploymentStatus() != EmploymentStatus.ACTIVE && employee.getEmploymentStatus() != EmploymentStatus.ON_LEAVE) {
                continue;
            }
            if (reviewRepository.existsByCycleIdAndEmployeeId(cycleId, employee.getId())) {
                continue;
            }
            ReviewEntity review = new ReviewEntity();
            review.setCycleId(cycleId);
            review.setEmployeeId(employee.getId());
            review.setBranchId(branchOf(employee));
            review.setDepartmentId(employee.getDepartment() == null ? null : employee.getDepartment().getId());
            review = reviewRepository.save(review);
            EmployeeEntity manager = employee.getReportingManager();
            if (manager != null && manager.getUserId() != null && !manager.getUserId().equals(employee.getUserId())) {
                addEvaluation(cycle, review, EvaluationKind.MANAGER, manager.getUserId());
                notify.add(manager.getUserId());
            }
            if (cycle.isSelfAssessment() && employee.getUserId() != null) {
                addEvaluation(cycle, review, EvaluationKind.SELF, employee.getUserId());
                notify.add(employee.getUserId());
            }
            added++;
        }
        if (added > 0) {
            audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "ReviewCycle", cycleId,
                    Map.of("action", "PARTICIPANTS_ADDED", "count", added));
        }
        if (cycle.getStatus() == CycleStatus.OPEN && !notify.isEmpty()) {
            notifyAssigned(cycle, notify);
        }
        return cycleDetail(access, cycle);
    }

    @Transactional
    public void removeReview(UserPrincipal principal, UUID reviewId) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewEntity review = requireReview(access, reviewId);
        boolean anySubmitted = evaluationRepository.findByReviewId(reviewId).stream().anyMatch(e -> e.getStatus() == EvaluationStatus.SUBMITTED);
        if (anySubmitted || review.getStatus().compareTo(ReviewStatus.SUBMITTED) >= 0) {
            throw new ApiException(409, "Evaluations have been submitted for this review; it cannot be removed");
        }
        evaluationRepository.findByReviewId(reviewId).forEach(e -> {
            ratingRepository.deleteByEvaluationId(e.getId());
            evaluationRepository.delete(e);
        });
        reviewRepository.delete(review);
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "Review", reviewId, Map.of("action", "PARTICIPANT_REMOVED"));
    }

    @Transactional
    public CycleDetail openCycle(UserPrincipal principal, UUID id) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewCycleEntity cycle = requireCycle(id);
        if (cycle.getStatus() != CycleStatus.DRAFT) {
            throw new ApiException(409, "Only a draft cycle can be opened");
        }
        List<ReviewEntity> reviews = reviewRepository.findByCycleId(id);
        if (reviews.isEmpty()) {
            throw new ApiException(400, "Add employees to the cycle before opening it");
        }
        cycle.setStatus(CycleStatus.OPEN);
        cycle.setOpenedAt(Instant.now());
        cycleRepository.save(cycle);
        List<UUID> evaluators = evaluationRepository.findByReviewIdIn(reviews.stream().map(ReviewEntity::getId).toList())
                .stream().map(ReviewEvaluationEntity::getEvaluatorUserId).distinct().toList();
        notifyAssigned(cycle, evaluators);
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "ReviewCycle", id, Map.of("action", "CYCLE_OPENED"));
        return cycleDetail(access, cycle);
    }

    @Transactional
    public CycleDetail closeCycle(UserPrincipal principal, UUID id) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewCycleEntity cycle = requireCycle(id);
        if (cycle.getStatus() != CycleStatus.OPEN) {
            throw new ApiException(409, "Only an open cycle can be closed");
        }
        cycle.setStatus(CycleStatus.CLOSED);
        cycle.setClosedAt(Instant.now());
        cycleRepository.save(cycle);
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "ReviewCycle", id, Map.of("action", "CYCLE_CLOSED"));
        return cycleDetail(access, cycle);
    }

    // ================================================================ reviews (HR)

    @Transactional(readOnly = true)
    public ReviewDetail review(UserPrincipal principal, UUID id) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        return reviewDetail(requireReview(access, id), false);
    }

    @Transactional
    public ReviewDetail addEvaluator(UserPrincipal principal, UUID reviewId, EvaluatorRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewEntity review = requireReview(access, reviewId);
        ReviewCycleEntity cycle = requireCycle(review.getCycleId());
        if (cycle.getStatus() == CycleStatus.CLOSED || review.getStatus().compareTo(ReviewStatus.REVIEWED) >= 0) {
            throw new ApiException(409, "This review is finished");
        }
        if (request.kind() == EvaluationKind.SELF) {
            throw new ApiException(400, "Self-assessments are added with the employee");
        }
        if (request.kind() == EvaluationKind.PEER && !cycle.isPeerReviews()) {
            throw new ApiException(400, "Peer reviews are not enabled for this cycle");
        }
        UserEntity evaluator = userRepository.findById(request.userId()).filter(UserEntity::isActive)
                .orElseThrow(() -> new ApiException(404, "Evaluator not found"));
        if (evaluator.getRole() == Role.CUSTOMER) {
            throw new ApiException(400, "Evaluators must be staff");
        }
        EmployeeEntity employee = employeeRepository.findById(review.getEmployeeId()).orElseThrow();
        if (evaluator.getId().equals(employee.getUserId())) {
            throw new ApiException(400, "Employees cannot evaluate themselves except in their self-assessment");
        }
        if (evaluationRepository.existsByReviewIdAndEvaluatorUserIdAndKind(reviewId, evaluator.getId(), request.kind())) {
            throw new ApiException(409, "This person is already an evaluator of this kind on the review");
        }
        addEvaluation(cycle, review, request.kind(), evaluator.getId());
        refreshProgress(review);
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "Review", reviewId,
                Map.of("action", "EVALUATOR_ADDED", "kind", request.kind().name()));
        if (cycle.getStatus() == CycleStatus.OPEN) {
            notifyAssigned(cycle, List.of(evaluator.getId()));
        }
        return reviewDetail(review, false);
    }

    @Transactional
    public ReviewDetail removeEvaluation(UserPrincipal principal, UUID evaluationId) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewEvaluationEntity evaluation = evaluationRepository.findById(evaluationId)
                .orElseThrow(() -> new ApiException(404, "Evaluation not found"));
        ReviewEntity review = requireReview(access, evaluation.getReviewId());
        if (evaluation.getStatus() == EvaluationStatus.SUBMITTED) {
            throw new ApiException(409, "A submitted evaluation cannot be removed");
        }
        ratingRepository.deleteByEvaluationId(evaluationId);
        evaluationRepository.delete(evaluation);
        evaluationRepository.flush();
        refreshProgress(review);
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "Review", review.getId(),
                Map.of("action", "EVALUATOR_REMOVED", "kind", evaluation.getKind().name()));
        return reviewDetail(review, false);
    }

    /**
     * HR finalises a review: the overall score is computed from manager and supervisor evaluations, a rating label is
     * set, and HR records recommendations and development objectives. Pending evaluations stay pending but no longer
     * count. Needs at least one submitted manager or supervisor evaluation.
     */
    @Transactional
    public ReviewDetail finalizeReview(UserPrincipal principal, UUID id, FinalizeRequest request) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewEntity review = requireReview(access, id);
        if (review.getStatus() == ReviewStatus.COMPLETED) {
            throw new ApiException(409, "This review has already been released");
        }
        ReviewCycleEntity cycle = requireCycle(review.getCycleId());
        ReviewTemplateEntity template = templateRepository.findById(cycle.getTemplateId()).orElseThrow();
        BigDecimal overall = PerformanceScoring.overallScore(evaluationRepository.findByReviewId(id));
        if (overall == null) {
            throw new ApiException(400, "A manager or supervisor evaluation must be submitted before the review can be finalised");
        }
        review.setOverallScore(overall);
        review.setRatingLabel(PerformanceScoring.ratingLabel(overall, template.getScaleMin(), template.getScaleMax()));
        review.setRecommendations(blankToNull(request.recommendations()));
        review.setDevelopmentObjectives(blankToNull(request.developmentObjectives()));
        review.setHrComments(blankToNull(request.hrComments()));
        review.setStatus(ReviewStatus.REVIEWED);
        review.setFinalizedBy(access.userId());
        review.setFinalizedAt(Instant.now());
        reviewRepository.save(review);
        // Training recommendations written by evaluators become open recommendations for HR (Training > Recommendations).
        training.captureFromReview(id, access.userId());
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_REVIEW_FINALIZED, "Review", id,
                Map.of("score", overall.toPlainString(), "rating", review.getRatingLabel()));
        return reviewDetail(review, false);
    }

    /** Makes a finalised review visible to the employee and tells them. */
    @Transactional
    public ReviewDetail releaseReview(UserPrincipal principal, UUID id) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewEntity review = requireReview(access, id);
        if (review.getStatus() != ReviewStatus.REVIEWED) {
            throw new ApiException(409, "Finalise the review before releasing it");
        }
        review.setStatus(ReviewStatus.COMPLETED);
        review.setReleasedBy(access.userId());
        review.setReleasedAt(Instant.now());
        reviewRepository.save(review);
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_REVIEW_RELEASED, "Review", id, Map.of());
        employeeRepository.findById(review.getEmployeeId()).map(EmployeeEntity::getUserId).ifPresent(userId ->
                notifications.publish(Notice.of(NotificationType.PERFORMANCE_REVIEW_RELEASED, "review:" + id + ":released")
                        .to(userId).actor(access.userId())
                        .title("Your Performance Review Is Ready")
                        .message("Your review for " + requireCycle(review.getCycleId()).getName() + " has been shared with you.")
                        .action("/hr/my-reviews?focus=" + id)
                        .related("PerformanceReview", id)));
        return reviewDetail(review, false);
    }

    @Transactional(readOnly = true)
    public List<HistoryEntry> employeeHistory(UserPrincipal principal, UUID employeeId) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        EmployeeEntity employee = employeeRepository.findById(employeeId).orElseThrow(() -> new ApiException(404, "Employee not found"));
        access.assertBranch(branchOf(employee));
        return history(reviewRepository.findByEmployeeIdOrderByCreatedAtDesc(employeeId), false);
    }

    // ================================================================ evaluators and employees

    /** Evaluations assigned to the signed-in user in open cycles, plus the ones they already submitted. */
    @Transactional(readOnly = true)
    public List<AssignmentView> myEvaluations(UserPrincipal principal) {
        UUID userId = principal.userId();
        List<ReviewEvaluationEntity> mine = evaluationRepository.findByEvaluatorUserIdOrderByCreatedAtDesc(userId);
        Map<UUID, ReviewEntity> reviews = reviewRepository.findAllById(mine.stream().map(ReviewEvaluationEntity::getReviewId).toList())
                .stream().collect(Collectors.toMap(ReviewEntity::getId, Function.identity()));
        Map<UUID, ReviewCycleEntity> cycles = cycleRepository.findAllById(reviews.values().stream().map(ReviewEntity::getCycleId).toList())
                .stream().collect(Collectors.toMap(ReviewCycleEntity::getId, Function.identity()));
        Map<UUID, EmployeeEntity> employees = employeeRepository.findByIdIn(reviews.values().stream().map(ReviewEntity::getEmployeeId).toList())
                .stream().collect(Collectors.toMap(EmployeeEntity::getId, Function.identity()));
        LocalDate today = LocalDate.now(zone);
        List<AssignmentView> out = new ArrayList<>();
        for (ReviewEvaluationEntity e : mine) {
            ReviewEntity review = reviews.get(e.getReviewId());
            ReviewCycleEntity cycle = review == null ? null : cycles.get(review.getCycleId());
            if (cycle == null || cycle.getStatus() == CycleStatus.DRAFT) continue;
            if (e.getStatus() == EvaluationStatus.PENDING && cycle.getStatus() != CycleStatus.OPEN) continue;
            EmployeeEntity employee = employees.get(review.getEmployeeId());
            out.add(new AssignmentView(e.getId(), review.getId(), cycle.getId(), cycle.getName(), e.getKind(), e.getStatus(),
                    employee == null ? null : employee.getId(), employee == null ? null : employee.fullName(),
                    e.getDueDate(), e.getStatus() == EvaluationStatus.PENDING && e.getDueDate() != null && e.getDueDate().isBefore(today),
                    e.getWeightedScore(), e.getSubmittedAt()));
        }
        return out;
    }

    /** The evaluation form: for its evaluator, or for HR. */
    @Transactional(readOnly = true)
    public EvaluationForm evaluation(UserPrincipal principal, UUID id) {
        ReviewEvaluationEntity evaluation = evaluationRepository.findById(id).orElseThrow(() -> new ApiException(404, "Evaluation not found"));
        ReviewEntity review = reviewRepository.findById(evaluation.getReviewId()).orElseThrow();
        if (!evaluation.getEvaluatorUserId().equals(principal.userId())) {
            HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
            access.assertBranch(review.getBranchId());
        }
        return evaluationForm(evaluation, review);
    }

    /**
     * Saves an evaluation as a draft, or submits it ({@code submit = true}). Only its evaluator can, only while the cycle is
     * open and the evaluation is pending. Submitting needs a rating for every criterion and records the weighted score.
     */
    @Transactional
    public EvaluationForm saveEvaluation(UserPrincipal principal, UUID id, EvaluationRequest request) {
        ReviewEvaluationEntity evaluation = evaluationRepository.findById(id).orElseThrow(() -> new ApiException(404, "Evaluation not found"));
        if (!evaluation.getEvaluatorUserId().equals(principal.userId())) {
            throw new ApiException(403, "Only the assigned evaluator can fill in this evaluation");
        }
        if (request.version() != null && request.version() != evaluation.getVersion()) {
            throw new ApiException(409, "This evaluation was changed elsewhere. Reload it and try again");
        }
        ReviewEntity review = reviewRepository.findById(evaluation.getReviewId()).orElseThrow();
        ReviewCycleEntity cycle = requireCycle(review.getCycleId());
        if (cycle.getStatus() != CycleStatus.OPEN) {
            throw new ApiException(409, "This review cycle is not open");
        }
        if (evaluation.getStatus() == EvaluationStatus.SUBMITTED) {
            throw new ApiException(409, "This evaluation has already been submitted");
        }
        if (review.getStatus().compareTo(ReviewStatus.REVIEWED) >= 0) {
            throw new ApiException(409, "HR has already finalised this review");
        }
        ReviewTemplateEntity template = templateRepository.findById(cycle.getTemplateId()).orElseThrow();
        List<ReviewCriterionEntity> criteria = criterionRepository.findByTemplateIdOrderBySortOrderAsc(template.getId());
        Set<UUID> criterionIds = criteria.stream().map(ReviewCriterionEntity::getId).collect(Collectors.toSet());
        Map<UUID, RatingRequest> ratings = new LinkedHashMap<>();
        for (RatingRequest r : request.ratings() == null ? List.<RatingRequest>of() : request.ratings()) {
            if (!criterionIds.contains(r.criterionId())) {
                throw new ApiException(400, "Unknown criterion");
            }
            if (r.rating() < template.getScaleMin() || r.rating() > template.getScaleMax()) {
                throw new ApiException(400, "Ratings must be between " + template.getScaleMin() + " and " + template.getScaleMax());
            }
            ratings.put(r.criterionId(), r);
        }
        ratingRepository.deleteByEvaluationId(id);
        ratingRepository.flush();
        for (RatingRequest r : ratings.values()) {
            ratingRepository.save(new ReviewRatingEntity(id, r.criterionId(), r.rating(), blankToNull(r.comment())));
        }
        evaluation.setStrengths(blankToNull(request.strengths()));
        evaluation.setImprovements(blankToNull(request.improvements()));
        evaluation.setGoalsAchieved(blankToNull(request.goalsAchieved()));
        evaluation.setChallenges(blankToNull(request.challenges()));
        evaluation.setTrainingRecommendations(blankToNull(request.trainingRecommendations()));
        evaluation.setComments(blankToNull(request.comments()));
        if (Boolean.TRUE.equals(request.submit())) {
            if (ratings.size() != criteria.size()) {
                throw new ApiException(400, "Rate every criterion before submitting");
            }
            Map<UUID, Integer> values = new HashMap<>();
            ratings.values().forEach(r -> values.put(r.criterionId(), r.rating()));
            evaluation.setWeightedScore(PerformanceScoring.weightedScore(values, criteria));
            evaluation.setStatus(EvaluationStatus.SUBMITTED);
            evaluation.setSubmittedAt(Instant.now());
        } else {
            evaluation.setWeightedScore(null);
        }
        evaluation = evaluationRepository.saveAndFlush(evaluation);
        if (evaluation.getStatus() == EvaluationStatus.SUBMITTED) {
            refreshProgress(review);
            audit.log(principal.userId(), AuditAction.HR_PERFORMANCE_EVALUATION_SUBMITTED, "ReviewEvaluation", id,
                    Map.of("kind", evaluation.getKind().name()));
        }
        return evaluationForm(evaluation, review);
    }

    /** The signed-in employee's released reviews (newest first). */
    @Transactional(readOnly = true)
    public List<ReviewDetail> myReviews(UserPrincipal principal) {
        EmployeeEntity me = employeeRepository.findByUserId(principal.userId()).orElse(null);
        if (me == null) {
            return List.of();
        }
        return reviewRepository.findByEmployeeIdOrderByCreatedAtDesc(me.getId()).stream()
                .filter(r -> r.getStatus() == ReviewStatus.COMPLETED)
                .map(r -> reviewDetail(r, true))
                .toList();
    }

    /** Active staff logins that can be named as evaluators (supervisor or peer). */
    @Transactional(readOnly = true)
    public List<EvaluatorCandidate> evaluatorCandidates(UserPrincipal principal) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        return userRepository.findByRoleInAndActiveTrueOrderByNameAsc(EnumSet.of(Role.ADMIN, Role.MANAGER, Role.CASHIER, Role.RIDER, Role.HR, Role.CHEF, Role.STORE))
                .stream()
                .filter(u -> u.getBranch() == null ? access.allBranches() || u.getRole() == Role.ADMIN || u.getRole() == Role.HR : access.canSeeBranch(u.getBranch().getId()))
                .map(u -> new EvaluatorCandidate(u.getId(), u.getName(), u.getRole().name(), u.getBranch() == null ? null : u.getBranch().getName()))
                .toList();
    }

    // ================================================================ dashboard and export

    @Transactional(readOnly = true)
    public Dashboard dashboard(UserPrincipal principal, UUID cycleId, UUID branchId) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        if (branchId != null) access.assertBranch(branchId);
        List<ReviewCycleEntity> cycles = cycleRepository.findAllByOrderByPeriodEndDescCreatedAtDesc();
        List<ReviewEntity> all = reviewRepository.findByCycleIdIn(cycles.stream().map(ReviewCycleEntity::getId).toList()).stream()
                .filter(r -> access.canSeeBranch(r.getBranchId()))
                .filter(r -> branchId == null || branchId.equals(r.getBranchId()))
                .toList();
        List<ReviewEntity> scoped = cycleId == null ? all : all.stream().filter(r -> r.getCycleId().equals(cycleId)).toList();
        Map<ReviewStatus, Long> byStatus = new EnumMap<>(ReviewStatus.class);
        for (ReviewStatus s : ReviewStatus.values()) byStatus.put(s, 0L);
        scoped.forEach(r -> byStatus.merge(r.getStatus(), 1L, Long::sum));
        LocalDate today = LocalDate.now(zone);
        List<ReviewEvaluationEntity> evaluations = evaluationRepository.findByReviewIdIn(scoped.stream().map(ReviewEntity::getId).toList());
        Map<UUID, ReviewCycleEntity> cycleById = cycles.stream().collect(Collectors.toMap(ReviewCycleEntity::getId, Function.identity()));
        Map<UUID, ReviewEntity> reviewById = scoped.stream().collect(Collectors.toMap(ReviewEntity::getId, Function.identity()));
        long outstanding = evaluations.stream().filter(e -> e.getStatus() == EvaluationStatus.PENDING)
                .filter(e -> cycleById.get(reviewById.get(e.getReviewId()).getCycleId()).getStatus() == CycleStatus.OPEN).count();
        long overdue = evaluations.stream().filter(e -> e.getStatus() == EvaluationStatus.PENDING && e.getDueDate() != null && e.getDueDate().isBefore(today))
                .filter(e -> cycleById.get(reviewById.get(e.getReviewId()).getCycleId()).getStatus() == CycleStatus.OPEN).count();

        Map<UUID, String> departmentNames = departmentRepository.findAll().stream().collect(Collectors.toMap(DepartmentEntity::getId, DepartmentEntity::getName));
        Map<UUID, String> branchNames = branchRepository.findAll().stream().collect(Collectors.toMap(BranchEntity::getId, BranchEntity::getName));
        List<ReviewEntity> scored = scoped.stream().filter(r -> r.getOverallScore() != null).toList();
        List<GroupScore> byDepartment = groupScores(scored, ReviewEntity::getDepartmentId, departmentNames, "No department");
        List<GroupScore> byBranch = groupScores(scored, ReviewEntity::getBranchId, branchNames, "No branch");
        // Trend: average finalised score per cycle, oldest first.
        List<TrendPoint> trend = new ArrayList<>();
        Map<UUID, List<ReviewEntity>> allByCycle = all.stream().filter(r -> r.getOverallScore() != null).collect(Collectors.groupingBy(ReviewEntity::getCycleId));
        for (int i = cycles.size() - 1; i >= 0; i--) {
            ReviewCycleEntity c = cycles.get(i);
            List<ReviewEntity> rows = allByCycle.getOrDefault(c.getId(), List.of());
            if (!rows.isEmpty()) {
                trend.add(new TrendPoint(c.getId(), c.getName(), c.getPeriodEnd(), average(rows), rows.size()));
            }
        }
        return new Dashboard(scoped.size(), byStatus, outstanding, overdue, average(scored), byDepartment, byBranch, trend);
    }

    private static List<GroupScore> groupScores(List<ReviewEntity> rows, Function<ReviewEntity, UUID> key, Map<UUID, String> names, String fallback) {
        Map<Optional<UUID>, List<ReviewEntity>> groups = rows.stream().collect(Collectors.groupingBy(r -> Optional.ofNullable(key.apply(r))));
        return groups.entrySet().stream()
                .map(e -> new GroupScore(e.getKey().orElse(null), e.getKey().map(names::get).orElse(fallback), average(e.getValue()), e.getValue().size()))
                .sorted(Comparator.comparing(GroupScore::name, Comparator.nullsLast(String::compareTo)))
                .toList();
    }

    private static BigDecimal average(List<ReviewEntity> rows) {
        List<BigDecimal> scores = rows.stream().map(ReviewEntity::getOverallScore).filter(Objects::nonNull).toList();
        if (scores.isEmpty()) return null;
        return scores.stream().reduce(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal.valueOf(scores.size()), 2, RoundingMode.HALF_UP);
    }

    @Transactional(readOnly = true)
    public byte[] exportCycle(UserPrincipal principal, UUID cycleId) {
        HrAccess access = accessService.require(principal, HrPermission.PERFORMANCE_MANAGE);
        ReviewCycleEntity cycle = requireCycle(cycleId);
        CycleDetail detail = cycleDetail(access, cycle);
        StringBuilder csv = new StringBuilder("Employee number,Employee,Department,Branch,Status,Manager score,Self score,Overall score,Rating,Finalised,Released\n");
        for (ReviewRow r : detail.reviews()) {
            csv.append(String.join(",", cell(r.employeeNumber()), cell(r.employeeName()), cell(r.departmentName()), cell(r.branchName()),
                    r.status().name(), num(r.managerScore()), num(r.selfScore()), num(r.overallScore()), cell(r.ratingLabel()),
                    r.finalizedAt() == null ? "" : r.finalizedAt().atZone(zone).toLocalDate().toString(),
                    r.releasedAt() == null ? "" : r.releasedAt().atZone(zone).toLocalDate().toString())).append('\n');
        }
        audit.log(access.userId(), AuditAction.HR_PERFORMANCE_CHANGED, "ReviewCycle", cycleId, Map.of("action", "EXPORTED"));
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    public String cycleName(UUID cycleId) {
        return cycleRepository.findById(cycleId).map(ReviewCycleEntity::getName).orElse("cycle");
    }

    private static String num(BigDecimal v) {
        return v == null ? "" : v.toPlainString();
    }

    /** CSV cell, quoted, with formula injection neutralised. */
    private static String cell(String v) {
        if (v == null) return "";
        String s = v;
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    // ================================================================ helpers

    private void addEvaluation(ReviewCycleEntity cycle, ReviewEntity review, EvaluationKind kind, UUID userId) {
        if (evaluationRepository.existsByReviewIdAndEvaluatorUserIdAndKind(review.getId(), userId, kind)) {
            return;
        }
        ReviewEvaluationEntity e = new ReviewEvaluationEntity();
        e.setReviewId(review.getId());
        e.setKind(kind);
        e.setEvaluatorUserId(userId);
        e.setDueDate(dueFor(cycle, kind));
        evaluationRepository.save(e);
    }

    private static LocalDate dueFor(ReviewCycleEntity cycle, EvaluationKind kind) {
        return kind == EvaluationKind.SELF && cycle.getSelfDue() != null ? cycle.getSelfDue() : cycle.getReviewDue();
    }

    private void refreshProgress(ReviewEntity review) {
        if (review.getStatus().compareTo(ReviewStatus.REVIEWED) >= 0) {
            return;
        }
        review.setStatus(PerformanceScoring.progress(evaluationRepository.findByReviewId(review.getId())));
        reviewRepository.save(review);
    }

    private void notifyAssigned(ReviewCycleEntity cycle, List<UUID> userIds) {
        if (userIds.isEmpty()) return;
        notifications.publish(Notice.of(NotificationType.PERFORMANCE_REVIEW_ASSIGNED, "review-cycle:" + cycle.getId() + ":assigned")
                .to(userIds)
                .title("Performance Review Assigned")
                .message("You have evaluations to complete for " + cycle.getName()
                        + (cycle.getReviewDue() == null ? "." : " by " + cycle.getReviewDue().format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.ENGLISH)) + "."))
                .action("/hr/my-reviews")
                .related("ReviewCycle", cycle.getId()));
    }

    private static UUID branchOf(EmployeeEntity e) {
        return e.getPrimaryBranch() == null ? null : e.getPrimaryBranch().getId();
    }

    private ReviewCycleEntity requireCycle(UUID id) {
        return cycleRepository.findById(id).orElseThrow(() -> new ApiException(404, "Review cycle not found"));
    }

    private ReviewEntity requireReview(HrAccess access, UUID id) {
        ReviewEntity review = reviewRepository.findById(id).orElseThrow(() -> new ApiException(404, "Review not found"));
        if (!access.canSeeBranch(review.getBranchId())) {
            throw new ApiException(404, "Review not found");
        }
        return review;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private TemplateView templateView(ReviewTemplateEntity t, List<ReviewCriterionEntity> criteria) {
        List<ReviewCriterionEntity> sorted = criteria.stream().sorted(Comparator.comparingInt(ReviewCriterionEntity::getSortOrder)).toList();
        return new TemplateView(t.getId(), t.getName(), t.getDescription(), t.getScaleMin(), t.getScaleMax(), t.isActive(),
                sorted.stream().map(c -> new CriterionView(c.getId(), c.getName(), c.getDescription(), c.getWeight())).toList(),
                cycleRepository.existsByTemplateId(t.getId()));
    }

    private CycleSummary cycleSummary(ReviewCycleEntity c, String templateName, List<ReviewEntity> reviews) {
        long done = reviews.stream().filter(r -> r.getStatus().compareTo(ReviewStatus.REVIEWED) >= 0).count();
        return new CycleSummary(c.getId(), c.getName(), c.getTemplateId(), templateName, c.getPeriodStart(), c.getPeriodEnd(),
                c.getSelfDue(), c.getReviewDue(), c.getStatus(), c.isSelfAssessment(), c.isPeerReviews(), reviews.size(), done);
    }

    private CycleDetail cycleDetail(HrAccess access, ReviewCycleEntity cycle) {
        List<ReviewEntity> reviews = reviewRepository.findByCycleId(cycle.getId()).stream()
                .filter(r -> access.canSeeBranch(r.getBranchId())).toList();
        Map<UUID, EmployeeEntity> employees = employeeRepository.findByIdIn(reviews.stream().map(ReviewEntity::getEmployeeId).toList())
                .stream().collect(Collectors.toMap(EmployeeEntity::getId, Function.identity()));
        Map<UUID, List<ReviewEvaluationEntity>> evaluations = evaluationRepository.findByReviewIdIn(reviews.stream().map(ReviewEntity::getId).toList())
                .stream().collect(Collectors.groupingBy(ReviewEvaluationEntity::getReviewId));
        Map<UUID, String> departmentNames = departmentRepository.findAll().stream().collect(Collectors.toMap(DepartmentEntity::getId, DepartmentEntity::getName));
        Map<UUID, String> branchNames = branchRepository.findAll().stream().collect(Collectors.toMap(BranchEntity::getId, BranchEntity::getName));
        LocalDate today = LocalDate.now(zone);
        List<ReviewRow> rows = reviews.stream().map(r -> {
            EmployeeEntity e = employees.get(r.getEmployeeId());
            List<ReviewEvaluationEntity> evs = evaluations.getOrDefault(r.getId(), List.of());
            long pending = evs.stream().filter(x -> x.getStatus() == EvaluationStatus.PENDING).count();
            boolean overdue = cycle.getStatus() == CycleStatus.OPEN && evs.stream()
                    .anyMatch(x -> x.getStatus() == EvaluationStatus.PENDING && x.getDueDate() != null && x.getDueDate().isBefore(today));
            return new ReviewRow(r.getId(), r.getEmployeeId(), e == null ? null : e.getEmployeeNumber(), e == null ? "Unknown" : e.fullName(),
                    r.getDepartmentId() == null ? null : departmentNames.get(r.getDepartmentId()),
                    r.getBranchId() == null ? null : branchNames.get(r.getBranchId()),
                    r.getStatus(), scoreOf(evs, EvaluationKind.MANAGER), scoreOf(evs, EvaluationKind.SELF), r.getOverallScore(),
                    r.getRatingLabel(), evs.size(), (int) pending, overdue, r.getFinalizedAt(), r.getReleasedAt());
        }).sorted(Comparator.comparing(ReviewRow::employeeName)).toList();
        ReviewTemplateEntity template = templateRepository.findById(cycle.getTemplateId()).orElseThrow();
        return new CycleDetail(cycleSummary(cycle, template.getName(), reviews),
                templateView(template, criterionRepository.findByTemplateIdOrderBySortOrderAsc(template.getId())), rows);
    }

    private static BigDecimal scoreOf(List<ReviewEvaluationEntity> evaluations, EvaluationKind kind) {
        List<BigDecimal> scores = evaluations.stream().filter(e -> e.getKind() == kind && e.getWeightedScore() != null)
                .map(ReviewEvaluationEntity::getWeightedScore).toList();
        if (scores.isEmpty()) return null;
        return scores.stream().reduce(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal.valueOf(scores.size()), 2, RoundingMode.HALF_UP);
    }

    /**
     * @param forEmployee the employee's own view: only submitted evaluations, peers anonymous, HR's private comments hidden.
     */
    private ReviewDetail reviewDetail(ReviewEntity review, boolean forEmployee) {
        ReviewCycleEntity cycle = requireCycle(review.getCycleId());
        ReviewTemplateEntity template = templateRepository.findById(cycle.getTemplateId()).orElseThrow();
        List<ReviewCriterionEntity> criteria = criterionRepository.findByTemplateIdOrderBySortOrderAsc(template.getId());
        EmployeeEntity employee = employeeRepository.findById(review.getEmployeeId()).orElseThrow();
        List<ReviewEvaluationEntity> evaluations = evaluationRepository.findByReviewId(review.getId()).stream()
                .filter(e -> !forEmployee || e.getStatus() == EvaluationStatus.SUBMITTED)
                .sorted(Comparator.comparing(ReviewEvaluationEntity::getKind))
                .toList();
        Map<UUID, List<ReviewRatingEntity>> ratings = ratingRepository.findByEvaluationIdIn(evaluations.stream().map(ReviewEvaluationEntity::getId).toList())
                .stream().collect(Collectors.groupingBy(ReviewRatingEntity::getEvaluationId));
        Map<UUID, String> userNames = userRepository.findAllById(evaluations.stream().map(ReviewEvaluationEntity::getEvaluatorUserId).toList())
                .stream().collect(Collectors.toMap(UserEntity::getId, UserEntity::getName));
        LocalDate today = LocalDate.now(zone);
        List<EvaluationView> views = evaluations.stream().map(e -> new EvaluationView(e.getId(), e.getKind(), e.getStatus(),
                forEmployee && e.getKind() == EvaluationKind.PEER ? null : e.getEvaluatorUserId(),
                forEmployee && e.getKind() == EvaluationKind.PEER ? "A colleague" : userNames.getOrDefault(e.getEvaluatorUserId(), "Unknown"),
                e.getDueDate(), e.getStatus() == EvaluationStatus.PENDING && e.getDueDate() != null && e.getDueDate().isBefore(today),
                e.getWeightedScore(), e.getStrengths(), e.getImprovements(), e.getGoalsAchieved(), e.getChallenges(),
                e.getTrainingRecommendations(), e.getComments(), e.getSubmittedAt(),
                ratings.getOrDefault(e.getId(), List.of()).stream().map(r -> new RatingView(r.getCriterionId(), r.getRating(), r.getComment())).toList()
        )).toList();
        return new ReviewDetail(review.getId(), cycle.getId(), cycle.getName(), cycle.getPeriodStart(), cycle.getPeriodEnd(),
                employee.getId(), employee.fullName(), review.getStatus(), review.getOverallScore(), review.getRatingLabel(),
                review.getRecommendations(), review.getDevelopmentObjectives(), forEmployee ? null : review.getHrComments(),
                review.getFinalizedAt(), review.getReleasedAt(), template.getScaleMin(), template.getScaleMax(),
                criteria.stream().map(c -> new CriterionView(c.getId(), c.getName(), c.getDescription(), c.getWeight())).toList(),
                views);
    }

    private EvaluationForm evaluationForm(ReviewEvaluationEntity e, ReviewEntity review) {
        ReviewCycleEntity cycle = requireCycle(review.getCycleId());
        ReviewTemplateEntity template = templateRepository.findById(cycle.getTemplateId()).orElseThrow();
        EmployeeEntity employee = employeeRepository.findById(review.getEmployeeId()).orElseThrow();
        return new EvaluationForm(e.getId(), review.getId(), cycle.getName(), cycle.getStatus(), cycle.getPeriodStart(), cycle.getPeriodEnd(),
                employee.getId(), employee.fullName(), e.getKind(), e.getStatus(), e.getDueDate(), template.getScaleMin(), template.getScaleMax(),
                criterionRepository.findByTemplateIdOrderBySortOrderAsc(template.getId()).stream()
                        .map(c -> new CriterionView(c.getId(), c.getName(), c.getDescription(), c.getWeight())).toList(),
                ratingRepository.findByEvaluationId(e.getId()).stream().map(r -> new RatingView(r.getCriterionId(), r.getRating(), r.getComment())).toList(),
                e.getStrengths(), e.getImprovements(), e.getGoalsAchieved(), e.getChallenges(), e.getTrainingRecommendations(), e.getComments(),
                e.getWeightedScore(), e.getSubmittedAt(), e.getVersion());
    }

    private List<HistoryEntry> history(List<ReviewEntity> reviews, boolean releasedOnly) {
        Map<UUID, ReviewCycleEntity> cycles = cycleRepository.findAllById(reviews.stream().map(ReviewEntity::getCycleId).toList())
                .stream().collect(Collectors.toMap(ReviewCycleEntity::getId, Function.identity()));
        List<HistoryEntry> out = new ArrayList<>();
        for (ReviewEntity r : reviews) {
            if (releasedOnly && r.getStatus() != ReviewStatus.COMPLETED) continue;
            ReviewCycleEntity c = cycles.get(r.getCycleId());
            List<ReviewEvaluationEntity> evs = evaluationRepository.findByReviewId(r.getId());
            String reviewers = userRepository.findAllById(evs.stream()
                            .filter(e -> e.getKind() == EvaluationKind.MANAGER || e.getKind() == EvaluationKind.SUPERVISOR)
                            .map(ReviewEvaluationEntity::getEvaluatorUserId).toList())
                    .stream().map(UserEntity::getName).sorted().collect(Collectors.joining(", "));
            out.add(new HistoryEntry(r.getId(), c.getId(), c.getName(), c.getPeriodStart(), c.getPeriodEnd(),
                    r.getFinalizedAt() == null ? null : r.getFinalizedAt().atZone(zone).toLocalDate(), reviewers.isEmpty() ? null : reviewers,
                    r.getStatus(), r.getOverallScore(), r.getRatingLabel(), r.getRecommendations(), r.getDevelopmentObjectives()));
        }
        return out;
    }

    // ================================================================ DTOs

    public record CriterionRequest(@NotBlank @Size(max = 120) String name, @Size(max = 500) String description,
                                   @NotNull @DecimalMin(value = "0.01") @DecimalMax("1000") BigDecimal weight) {}

    public record TemplateRequest(@NotBlank @Size(max = 120) String name, @Size(max = 1000) String description,
                                  int scaleMin, int scaleMax, Boolean active,
                                  @NotEmpty @Size(max = 30) List<@Valid CriterionRequest> criteria) {}

    public record CriterionView(UUID id, String name, String description, BigDecimal weight) {}

    public record TemplateView(UUID id, String name, String description, int scaleMin, int scaleMax, boolean active,
                               List<CriterionView> criteria, boolean inUse) {}

    public record CycleRequest(@NotBlank @Size(max = 160) String name, @NotNull UUID templateId,
                               @NotNull LocalDate periodStart, @NotNull LocalDate periodEnd, LocalDate selfDue,
                               @NotNull LocalDate reviewDue, Boolean selfAssessment, Boolean peerReviews) {}

    public record CycleSummary(UUID id, String name, UUID templateId, String templateName, LocalDate periodStart, LocalDate periodEnd,
                               LocalDate selfDue, LocalDate reviewDue, CycleStatus status, boolean selfAssessment, boolean peerReviews,
                               int participants, long finalised) {}

    public record ReviewRow(UUID id, UUID employeeId, String employeeNumber, String employeeName, String departmentName, String branchName,
                            ReviewStatus status, BigDecimal managerScore, BigDecimal selfScore, BigDecimal overallScore, String ratingLabel,
                            int evaluations, int pendingEvaluations, boolean overdue, Instant finalizedAt, Instant releasedAt) {}

    public record CycleDetail(CycleSummary cycle, TemplateView template, List<ReviewRow> reviews) {}

    public record ParticipantsRequest(@Size(max = 500) List<UUID> employeeIds, @Size(max = 50) List<UUID> departmentIds,
                                      @Size(max = 50) List<UUID> branchIds) {}

    public record EvaluatorRequest(@NotNull UUID userId, @NotNull EvaluationKind kind) {}

    public record FinalizeRequest(@Size(max = 4000) String recommendations, @Size(max = 4000) String developmentObjectives,
                                  @Size(max = 4000) String hrComments) {}

    public record RatingRequest(@NotNull UUID criterionId, int rating, @Size(max = 1000) String comment) {}

    public record EvaluationRequest(@Size(max = 30) List<@Valid RatingRequest> ratings,
                                    @Size(max = 4000) String strengths, @Size(max = 4000) String improvements,
                                    @Size(max = 4000) String goalsAchieved, @Size(max = 4000) String challenges,
                                    @Size(max = 4000) String trainingRecommendations, @Size(max = 4000) String comments,
                                    Boolean submit, Long version) {}

    public record RatingView(UUID criterionId, int rating, String comment) {}

    public record EvaluationView(UUID id, EvaluationKind kind, EvaluationStatus status, UUID evaluatorUserId, String evaluatorName,
                                 LocalDate dueDate, boolean overdue, BigDecimal weightedScore, String strengths, String improvements,
                                 String goalsAchieved, String challenges, String trainingRecommendations, String comments,
                                 Instant submittedAt, List<RatingView> ratings) {}

    public record ReviewDetail(UUID id, UUID cycleId, String cycleName, LocalDate periodStart, LocalDate periodEnd,
                               UUID employeeId, String employeeName, ReviewStatus status, BigDecimal overallScore, String ratingLabel,
                               String recommendations, String developmentObjectives, String hrComments,
                               Instant finalizedAt, Instant releasedAt, int scaleMin, int scaleMax,
                               List<CriterionView> criteria, List<EvaluationView> evaluations) {}

    public record AssignmentView(UUID evaluationId, UUID reviewId, UUID cycleId, String cycleName, EvaluationKind kind,
                                 EvaluationStatus status, UUID employeeId, String employeeName, LocalDate dueDate, boolean overdue,
                                 BigDecimal weightedScore, Instant submittedAt) {}

    public record EvaluationForm(UUID id, UUID reviewId, String cycleName, CycleStatus cycleStatus, LocalDate periodStart, LocalDate periodEnd,
                                 UUID employeeId, String employeeName, EvaluationKind kind, EvaluationStatus status, LocalDate dueDate,
                                 int scaleMin, int scaleMax, List<CriterionView> criteria, List<RatingView> ratings,
                                 String strengths, String improvements, String goalsAchieved, String challenges,
                                 String trainingRecommendations, String comments, BigDecimal weightedScore, Instant submittedAt, long version) {}

    public record HistoryEntry(UUID reviewId, UUID cycleId, String cycleName, LocalDate periodStart, LocalDate periodEnd,
                               LocalDate reviewDate, String reviewers, ReviewStatus status, BigDecimal overallScore, String ratingLabel,
                               String recommendations, String developmentObjectives) {}

    public record EvaluatorCandidate(UUID id, String name, String role, String branchName) {}

    public record GroupScore(UUID id, String name, BigDecimal averageScore, int reviews) {}

    public record TrendPoint(UUID cycleId, String cycleName, LocalDate periodEnd, BigDecimal averageScore, int reviews) {}

    public record Dashboard(int reviews, Map<ReviewStatus, Long> byStatus, long outstandingEvaluations, long overdueEvaluations,
                            BigDecimal averageScore, List<GroupScore> byDepartment, List<GroupScore> byBranch, List<TrendPoint> trend) {}
}
