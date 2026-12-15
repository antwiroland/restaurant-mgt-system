package com.restaurantmanager.core.hr.training;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/hr/training")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','HR','CHEF','STORE')")
public class TrainingController {
    private final TrainingService training;

    public TrainingController(TrainingService training) {
        this.training = training;
    }

    @GetMapping("/courses")
    public List<TrainingService.CourseSummary> courses(@RequestParam(required = false) CourseStatus status,
                                                       @AuthenticationPrincipal UserPrincipal principal) {
        return training.courses(principal, status);
    }

    @PostMapping("/courses")
    @ResponseStatus(HttpStatus.CREATED)
    public TrainingService.CourseDetail create(@Valid @RequestBody TrainingService.CourseRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return training.createCourse(principal, request);
    }

    @GetMapping("/courses/{id}")
    public TrainingService.CourseDetail course(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return training.course(principal, id);
    }

    @PutMapping("/courses/{id}")
    public TrainingService.CourseDetail update(@PathVariable UUID id, @Valid @RequestBody TrainingService.CourseRequest request,
                                               @AuthenticationPrincipal UserPrincipal principal) {
        return training.updateCourse(principal, id, request);
    }

    @PostMapping("/courses/{id}/status")
    public TrainingService.CourseDetail status(@PathVariable UUID id, @Valid @RequestBody TrainingService.StatusRequest request,
                                               @AuthenticationPrincipal UserPrincipal principal) {
        return training.changeStatus(principal, id, request.status());
    }

    @PostMapping("/courses/{id}/enroll")
    public TrainingService.EnrollResult enroll(@PathVariable UUID id, @Valid @RequestBody TrainingService.EnrollRequest request,
                                               @AuthenticationPrincipal UserPrincipal principal) {
        return training.enroll(principal, id, request);
    }

    @PostMapping("/enrollments/{id}/decision")
    public TrainingService.EnrollmentView decide(@PathVariable UUID id, @Valid @RequestBody TrainingService.DecisionRequest request,
                                                 @AuthenticationPrincipal UserPrincipal principal) {
        return training.decide(principal, id, request);
    }

    @PostMapping("/enrollments/{id}/attendance")
    public TrainingService.EnrollmentView attendance(@PathVariable UUID id, @Valid @RequestBody TrainingService.AttendanceRequest request,
                                                     @AuthenticationPrincipal UserPrincipal principal) {
        return training.recordAttendance(principal, id, request);
    }

    @PostMapping("/enrollments/{id}/result")
    public TrainingService.EnrollmentView result(@PathVariable UUID id, @Valid @RequestBody TrainingService.ResultRequest request,
                                                 @AuthenticationPrincipal UserPrincipal principal) {
        return training.recordResult(principal, id, request);
    }

    @PostMapping(value = "/enrollments/{id}/certificate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public TrainingService.EnrollmentView certificate(@PathVariable UUID id, @RequestPart("file") MultipartFile file,
                                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expiresOn,
                                                      @AuthenticationPrincipal UserPrincipal principal) {
        try {
            return training.uploadCertificate(principal, id, file.getBytes(), file.getOriginalFilename(), expiresOn);
        } catch (IOException e) {
            throw new ApiException(400, "Could not read the uploaded file");
        }
    }

    @GetMapping("/employees/{employeeId}")
    public TrainingService.TrainingRecord employeeRecord(@PathVariable UUID employeeId, @AuthenticationPrincipal UserPrincipal principal) {
        return training.employeeRecord(principal, employeeId);
    }

    @GetMapping("/recommendations")
    public List<TrainingService.RecommendationView> recommendations(@RequestParam(required = false) RecommendationStatus status,
                                                                    @AuthenticationPrincipal UserPrincipal principal) {
        return training.recommendations(principal, status);
    }

    @PostMapping("/recommendations")
    @ResponseStatus(HttpStatus.CREATED)
    public TrainingService.RecommendationView addRecommendation(@Valid @RequestBody TrainingService.AddRecommendationRequest request,
                                                                @AuthenticationPrincipal UserPrincipal principal) {
        return training.addRecommendation(principal, request);
    }

    @PostMapping("/recommendations/{id}/assign")
    public TrainingService.RecommendationView assign(@PathVariable UUID id, @Valid @RequestBody TrainingService.AssignRecommendationRequest request,
                                                     @AuthenticationPrincipal UserPrincipal principal) {
        return training.assignRecommendation(principal, id, request);
    }

    @PostMapping("/recommendations/{id}/dismiss")
    public TrainingService.RecommendationView dismiss(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return training.dismissRecommendation(principal, id);
    }

    @GetMapping("/dashboard")
    public TrainingService.Dashboard dashboard(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                               @RequestParam(required = false) UUID branchId,
                                               @AuthenticationPrincipal UserPrincipal principal) {
        return training.dashboard(principal, from, to, branchId);
    }

    @GetMapping(value = "/export", produces = "text/csv")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(required = false) UUID branchId,
                                         @AuthenticationPrincipal UserPrincipal principal) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("training" + (from != null ? "-" + from : "") + (to != null ? "-to-" + to : "") + ".csv").build());
        return ResponseEntity.ok().headers(headers).body(training.export(principal, from, to, branchId));
    }

    // self-service
    @GetMapping("/catalog")
    public List<TrainingService.CatalogEntry> catalog(@AuthenticationPrincipal UserPrincipal principal) {
        return training.catalog(principal);
    }

    @PostMapping("/courses/{id}/request")
    @ResponseStatus(HttpStatus.CREATED)
    public TrainingService.EnrollmentView request(@PathVariable UUID id, @Valid @RequestBody(required = false) TrainingService.RequestRequest request,
                                                  @AuthenticationPrincipal UserPrincipal principal) {
        return training.request(principal, id, request);
    }

    @PostMapping("/enrollments/{id}/withdraw")
    public TrainingService.EnrollmentView withdraw(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return training.withdraw(principal, id);
    }

    @GetMapping("/me")
    public TrainingService.TrainingRecord mine(@AuthenticationPrincipal UserPrincipal principal) {
        return training.myRecord(principal);
    }
}
