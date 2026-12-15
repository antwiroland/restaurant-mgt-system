package com.restaurantmanager.core.hr.performance;

import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/hr/performance")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','HR','CHEF','STORE')")
public class PerformanceController {
    private final PerformanceService performance;

    public PerformanceController(PerformanceService performance) {
        this.performance = performance;
    }

    // templates
    @GetMapping("/templates")
    public List<PerformanceService.TemplateView> templates(@AuthenticationPrincipal UserPrincipal principal) {
        return performance.templates(principal);
    }

    @PostMapping("/templates")
    @ResponseStatus(HttpStatus.CREATED)
    public PerformanceService.TemplateView createTemplate(@Valid @RequestBody PerformanceService.TemplateRequest request,
                                                          @AuthenticationPrincipal UserPrincipal principal) {
        return performance.createTemplate(principal, request);
    }

    @PutMapping("/templates/{id}")
    public PerformanceService.TemplateView updateTemplate(@PathVariable UUID id, @Valid @RequestBody PerformanceService.TemplateRequest request,
                                                          @AuthenticationPrincipal UserPrincipal principal) {
        return performance.updateTemplate(principal, id, request);
    }

    // cycles
    @GetMapping("/cycles")
    public List<PerformanceService.CycleSummary> cycles(@AuthenticationPrincipal UserPrincipal principal) {
        return performance.cycles(principal);
    }

    @PostMapping("/cycles")
    @ResponseStatus(HttpStatus.CREATED)
    public PerformanceService.CycleDetail createCycle(@Valid @RequestBody PerformanceService.CycleRequest request,
                                                      @AuthenticationPrincipal UserPrincipal principal) {
        return performance.createCycle(principal, request);
    }

    @GetMapping("/cycles/{id}")
    public PerformanceService.CycleDetail cycle(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return performance.cycle(principal, id);
    }

    @PutMapping("/cycles/{id}")
    public PerformanceService.CycleDetail updateCycle(@PathVariable UUID id, @Valid @RequestBody PerformanceService.CycleRequest request,
                                                      @AuthenticationPrincipal UserPrincipal principal) {
        return performance.updateCycle(principal, id, request);
    }

    @PostMapping("/cycles/{id}/participants")
    public PerformanceService.CycleDetail addParticipants(@PathVariable UUID id, @Valid @RequestBody PerformanceService.ParticipantsRequest request,
                                                          @AuthenticationPrincipal UserPrincipal principal) {
        return performance.addParticipants(principal, id, request);
    }

    @PostMapping("/cycles/{id}/open")
    public PerformanceService.CycleDetail open(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return performance.openCycle(principal, id);
    }

    @PostMapping("/cycles/{id}/close")
    public PerformanceService.CycleDetail close(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return performance.closeCycle(principal, id);
    }

    @GetMapping(value = "/cycles/{id}/export", produces = "text/csv")
    public ResponseEntity<byte[]> export(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        byte[] body = performance.exportCycle(principal, id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        String name = "performance-" + performance.cycleName(id).replaceAll("[^A-Za-z0-9-]+", "-").toLowerCase() + ".csv";
        headers.setContentDisposition(ContentDisposition.attachment().filename(name).build());
        return ResponseEntity.ok().headers(headers).body(body);
    }

    // reviews (HR)
    @GetMapping("/reviews/{id}")
    public PerformanceService.ReviewDetail review(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return performance.review(principal, id);
    }

    @DeleteMapping("/reviews/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeReview(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        performance.removeReview(principal, id);
    }

    @PostMapping("/reviews/{id}/evaluators")
    public PerformanceService.ReviewDetail addEvaluator(@PathVariable UUID id, @Valid @RequestBody PerformanceService.EvaluatorRequest request,
                                                        @AuthenticationPrincipal UserPrincipal principal) {
        return performance.addEvaluator(principal, id, request);
    }

    @PostMapping("/reviews/{id}/finalize")
    public PerformanceService.ReviewDetail finalizeReview(@PathVariable UUID id, @Valid @RequestBody PerformanceService.FinalizeRequest request,
                                                          @AuthenticationPrincipal UserPrincipal principal) {
        return performance.finalizeReview(principal, id, request);
    }

    @PostMapping("/reviews/{id}/release")
    public PerformanceService.ReviewDetail release(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return performance.releaseReview(principal, id);
    }

    @GetMapping("/evaluator-candidates")
    public List<PerformanceService.EvaluatorCandidate> evaluatorCandidates(@AuthenticationPrincipal UserPrincipal principal) {
        return performance.evaluatorCandidates(principal);
    }

    @GetMapping("/employees/{employeeId}/history")
    public List<PerformanceService.HistoryEntry> history(@PathVariable UUID employeeId, @AuthenticationPrincipal UserPrincipal principal) {
        return performance.employeeHistory(principal, employeeId);
    }

    @GetMapping("/dashboard")
    public PerformanceService.Dashboard dashboard(@RequestParam(required = false) UUID cycleId, @RequestParam(required = false) UUID branchId,
                                                  @AuthenticationPrincipal UserPrincipal principal) {
        return performance.dashboard(principal, cycleId, branchId);
    }

    // evaluators and employees
    @GetMapping("/my-evaluations")
    public List<PerformanceService.AssignmentView> myEvaluations(@AuthenticationPrincipal UserPrincipal principal) {
        return performance.myEvaluations(principal);
    }

    @GetMapping("/evaluations/{id}")
    public PerformanceService.EvaluationForm evaluation(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return performance.evaluation(principal, id);
    }

    @PutMapping("/evaluations/{id}")
    public PerformanceService.EvaluationForm saveEvaluation(@PathVariable UUID id, @Valid @RequestBody PerformanceService.EvaluationRequest request,
                                                            @AuthenticationPrincipal UserPrincipal principal) {
        return performance.saveEvaluation(principal, id, request);
    }

    @DeleteMapping("/evaluations/{id}")
    public PerformanceService.ReviewDetail removeEvaluation(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return performance.removeEvaluation(principal, id);
    }

    @GetMapping("/my-reviews")
    public List<PerformanceService.ReviewDetail> myReviews(@AuthenticationPrincipal UserPrincipal principal) {
        return performance.myReviews(principal);
    }
}
