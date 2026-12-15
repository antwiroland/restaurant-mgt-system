package com.restaurantmanager.core.hr.training;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.HrIntegrationTestSupport;
import com.restaurantmanager.core.hr.access.HrPermission;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HrTrainingIntegrationTest extends HrIntegrationTestSupport {
    private static final byte[] PDF = "%PDF-1.4\n%certificate\n".getBytes(StandardCharsets.US_ASCII);

    private BranchEntity accra;
    private BranchEntity kumasi;
    private UserEntity hr;
    private UserEntity managerUser;
    private UserEntity cashierUser;
    private UserEntity kumasiManager;
    private UUID managerEmployee;
    private UUID kofiEmployee;
    private UUID amaEmployee;

    @BeforeEach
    void setUpData() throws Exception {
        accra = branch("ACC");
        kumasi = branch("KSI");
        hr = staff("HR Officer", Role.HR, null);
        managerUser = staff("Accra Manager", Role.MANAGER, accra);
        cashierUser = staff("Kofi Cashier", Role.CASHIER, accra);
        kumasiManager = staff("Kumasi Manager", Role.MANAGER, kumasi);
        grant(kumasiManager, HrPermission.TRAINING_MANAGE, HrPermission.PERFORMANCE_MANAGE);

        Map<String, Object> mgr = employeeBody("Yaw", "Owusu", accra);
        mgr.put("userId", managerUser.getId());
        managerEmployee = UUID.fromString(json(postJson("/hr/employees", mgr, hr).andExpect(status().isCreated())).at("/summary/id").asText());
        Map<String, Object> kofi = employeeBody("Kofi", "Boateng", accra);
        kofi.put("userId", cashierUser.getId());
        kofi.put("reportingManagerId", managerEmployee);
        kofiEmployee = UUID.fromString(json(postJson("/hr/employees", kofi, hr).andExpect(status().isCreated())).at("/summary/id").asText());
        amaEmployee = createEmployee(hr, "Ama", "Mensah", kumasi);
    }

    private Map<String, Object> course(String title, Integer max, UUID branchId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("category", "Food safety");
        body.put("delivery", "EXTERNAL");
        body.put("provider", "Ghana Standards Authority");
        body.put("startDate", LocalDate.now().minusDays(3).toString());
        body.put("endDate", LocalDate.now().minusDays(1).toString());
        body.put("durationHours", 8);
        body.put("costPerParticipant", 250);
        body.put("maxParticipants", max);
        body.put("certificateValidMonths", 12);
        body.put("branchId", branchId);
        return body;
    }

    private String createCourse(Map<String, Object> body, UserEntity user) throws Exception {
        return json(postJson("/hr/training/courses", body, user).andExpect(status().isCreated())).at("/course/id").asText();
    }

    @Test
    void assignAttendResultCertificate_andReports() throws Exception {
        String courseId = createCourse(course("Food hygiene level 2", 1, null), hr);

        // Capacity: one place, two people → one skipped
        JsonNode enrolled = json(postJson("/hr/training/courses/" + courseId + "/enroll",
                Map.of("employeeIds", List.of(kofiEmployee, managerEmployee)), hr).andExpect(status().isOk()));
        assertThat(enrolled.get("added").asInt()).isEqualTo(1);
        assertThat(enrolled.get("skipped")).hasSize(1);
        assertThat(enrolled.get("skipped").get(0).asText()).contains("full");
        String enrollment = enrolled.at("/course/enrollments/0/id").asText();
        String who = enrolled.at("/course/enrollments/0/employeeName").asText();
        UUID whoId = UUID.fromString(enrolled.at("/course/enrollments/0/employeeId").asText());

        // Course cannot complete while a participant has no result; certificate needs a completion first
        postJson("/hr/training/courses/" + courseId + "/status", Map.of("status", "IN_PROGRESS"), hr).andExpect(status().isOk());
        postJson("/hr/training/courses/" + courseId + "/status", Map.of("status", "COMPLETED"), hr).andExpect(status().isConflict());
        mockMvc.perform(multipart("/hr/training/enrollments/" + enrollment + "/certificate")
                .file(new MockMultipartFile("file", "cert.pdf", "application/pdf", PDF))
                .header("Authorization", bearer(hr))).andExpect(status().isConflict());

        postJson("/hr/training/enrollments/" + enrollment + "/attendance", Map.of("hoursAttended", 7.5), hr)
                .andExpect(status().isOk()).andExpect(jsonPath("$.trainingHours").value(7.5));
        LocalDate done = LocalDate.now().minusDays(1);
        postJson("/hr/training/enrollments/" + enrollment + "/result",
                Map.of("status", "COMPLETED", "completedOn", done.toString(), "assessmentScore", 82), hr)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.certificateExpiresOn").value(done.plusMonths(12).toString()));
        postJson("/hr/training/enrollments/" + enrollment + "/result",
                Map.of("status", "COMPLETED", "completedOn", LocalDate.now().plusDays(3).toString()), hr).andExpect(status().isBadRequest());

        JsonNode withCert = json(mockMvc.perform(multipart("/hr/training/enrollments/" + enrollment + "/certificate")
                .file(new MockMultipartFile("file", "cert.pdf", "application/pdf", PDF))
                .header("Authorization", bearer(hr))).andExpect(status().isOk()));
        assertThat(withCert.get("certificateDocumentId").isNull()).isFalse();
        // Stored as the employee's training certificate document
        JsonNode docs = json(getJson("/hr/employees/" + whoId + "/documents", hr).andExpect(status().isOk()));
        assertThat(docs.toString()).contains("TRAINING_CERTIFICATE");

        postJson("/hr/training/courses/" + courseId + "/status", Map.of("status", "COMPLETED"), hr).andExpect(status().isOk());

        JsonNode record = json(getJson("/hr/training/employees/" + whoId, hr).andExpect(status().isOk()));
        assertThat(record.get("totalHours").asDouble()).isEqualTo(7.5);
        assertThat(record.get("totalCost").asDouble()).isEqualTo(250.0);
        assertThat(record.get("completed").asInt()).isEqualTo(1);

        JsonNode dash = json(getJson("/hr/training/dashboard", hr).andExpect(status().isOk()));
        assertThat(dash.get("employeesTrained").asInt()).isEqualTo(1);
        assertThat(dash.get("completionRate").asDouble()).isEqualTo(100.0);
        assertThat(dash.get("expenditure").asDouble()).isEqualTo(250.0);
        assertThat(dash.get("byBranch").get(0).get("name").asText()).isEqualTo(accra.getName());

        String csv = getJson("/hr/training/export", hr).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(csv).contains(who).contains("Food hygiene level 2").contains("COMPLETED").contains("250.00");
        assertThat(auditLogRepository.findAll()).anyMatch(a -> a.getAction() == AuditAction.HR_TRAINING_RESULT_RECORDED);
    }

    @Test
    void employeeRequest_approval_withdrawal_andPrerequisites() throws Exception {
        String basics = createCourse(course("Basics", null, null), hr);
        Map<String, Object> advanced = course("Advanced", null, accra.getId());
        advanced.put("startDate", LocalDate.now().plusDays(10).toString());
        advanced.put("endDate", LocalDate.now().plusDays(11).toString());
        advanced.put("prerequisiteCourseId", basics);
        String advancedId = createCourse(advanced, hr);
        String kumasiOnly = createCourse(course("Kumasi induction", null, kumasi.getId()), hr);

        // The Kofi catalogue lists the org-wide and Accra courses, not the Kumasi one
        JsonNode catalog = json(getJson("/hr/training/catalog", cashierUser).andExpect(status().isOk()));
        assertThat(catalog.toString()).contains("Advanced").contains("Basics").doesNotContain("Kumasi induction");
        postJson("/hr/training/courses/" + kumasiOnly + "/request", Map.of(), cashierUser).andExpect(status().isNotFound());

        String request = json(postJson("/hr/training/courses/" + advancedId + "/request", Map.of("reason", "Want to lead shifts"), cashierUser)
                .andExpect(status().isCreated())).get("id").asText();
        postJson("/hr/training/courses/" + advancedId + "/request", Map.of(), cashierUser).andExpect(status().isConflict());

        // Prerequisite missing: approval refused unless overridden
        postJson("/hr/training/enrollments/" + request + "/decision", Map.of("approve", true), hr).andExpect(status().isConflict());
        postJson("/hr/training/enrollments/" + request + "/decision", Map.of("approve", true, "overridePrerequisite", true), hr)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ENROLLED"));

        // Kofi withdraws before it starts, and may request again
        postJson("/hr/training/enrollments/" + request + "/withdraw", Map.of(), cashierUser)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WITHDRAWN"));
        postJson("/hr/training/enrollments/" + request + "/withdraw", Map.of(), managerUser).andExpect(status().isNotFound());
        postJson("/hr/training/courses/" + advancedId + "/request", Map.of(), cashierUser).andExpect(status().isCreated());

        JsonNode mine = json(getJson("/hr/training/me", cashierUser).andExpect(status().isOk()));
        assertThat(mine.get("enrollments")).hasSize(1);
        assertThat(mine.get("totalCost").isNull()).isTrue();

        // Cancelling the course rejects the pending request
        postJson("/hr/training/courses/" + advancedId + "/status", Map.of("status", "CANCELLED"), hr).andExpect(status().isOk());
        assertThat(json(getJson("/hr/training/me", cashierUser)).at("/enrollments/0/status").asText()).isEqualTo("REJECTED");
    }

    @Test
    void permissionsAndBranchIsolation() throws Exception {
        getJson("/hr/training/courses", cashierUser).andExpect(status().isForbidden());
        getJson("/hr/training/courses", managerUser).andExpect(status().isForbidden());

        String accraCourse = createCourse(course("Accra barista", null, accra.getId()), hr);
        // Kumasi manager: cannot create org-wide or Accra courses, cannot see the Accra course, cannot enrol Accra staff
        postJson("/hr/training/courses", course("Everywhere", null, null), kumasiManager).andExpect(status().isForbidden());
        postJson("/hr/training/courses", course("Accra", null, accra.getId()), kumasiManager).andExpect(status().isForbidden());
        getJson("/hr/training/courses/" + accraCourse, kumasiManager).andExpect(status().isNotFound());
        String kumasiCourse = createCourse(course("Kumasi barista", null, kumasi.getId()), kumasiManager);
        postJson("/hr/training/courses/" + kumasiCourse + "/enroll", Map.of("employeeIds", List.of(kofiEmployee)), kumasiManager)
                .andExpect(status().isForbidden());
        postJson("/hr/training/courses/" + kumasiCourse + "/enroll", Map.of("branchIds", List.of(kumasi.getId())), kumasiManager)
                .andExpect(status().isOk()).andExpect(jsonPath("$.added").value(1));
        getJson("/hr/training/employees/" + kofiEmployee, kumasiManager).andExpect(status().isForbidden());
        getJson("/hr/training/employees/" + amaEmployee, kumasiManager).andExpect(status().isOk());

        // The maximum cannot drop below the places already taken
        Map<String, Object> shrink = course("Kumasi barista", null, kumasi.getId());
        shrink.put("maxParticipants", 1);
        putJson("/hr/training/courses/" + kumasiCourse, shrink, kumasiManager).andExpect(status().isOk());
        postJson("/hr/training/courses/" + kumasiCourse + "/enroll", Map.of("employeeIds", List.of(amaEmployee)), kumasiManager)
                .andExpect(status().isOk()).andExpect(jsonPath("$.added").value(0));
    }

    @Test
    void performanceRecommendation_becomesTrainingAssignment() throws Exception {
        Map<String, Object> template = new LinkedHashMap<>();
        template.put("name", "FOH");
        template.put("scaleMin", 1);
        template.put("scaleMax", 5);
        template.put("criteria", List.of(Map.of("name", "Service", "weight", 1)));
        JsonNode t = json(postJson("/hr/performance/templates", template, hr).andExpect(status().isCreated()));
        Map<String, Object> cycle = new LinkedHashMap<>();
        cycle.put("name", "H2");
        cycle.put("templateId", t.get("id").asText());
        cycle.put("periodStart", "2026-07-01");
        cycle.put("periodEnd", "2026-12-31");
        cycle.put("reviewDue", LocalDate.now().plusDays(10).toString());
        String cycleId = json(postJson("/hr/performance/cycles", cycle, hr).andExpect(status().isCreated())).at("/cycle/id").asText();
        postJson("/hr/performance/cycles/" + cycleId + "/participants", Map.of("employeeIds", List.of(kofiEmployee)), hr).andExpect(status().isOk());
        postJson("/hr/performance/cycles/" + cycleId + "/open", Map.of(), hr).andExpect(status().isOk());
        String evaluationId = json(getJson("/hr/performance/my-evaluations", managerUser)).get(0).get("evaluationId").asText();
        Map<String, Object> rating = new LinkedHashMap<>();
        rating.put("ratings", List.of(Map.of("criterionId", t.at("/criteria/0/id").asText(), "rating", 3)));
        rating.put("trainingRecommendations", "Wine service course");
        rating.put("submit", true);
        putJson("/hr/performance/evaluations/" + evaluationId, rating, managerUser).andExpect(status().isOk());
        String reviewId = json(getJson("/hr/performance/cycles/" + cycleId, hr)).at("/reviews/0/id").asText();
        postJson("/hr/performance/reviews/" + reviewId + "/finalize", Map.of(), hr).andExpect(status().isOk());

        JsonNode open = json(getJson("/hr/training/recommendations?status=OPEN", hr).andExpect(status().isOk()));
        assertThat(open).hasSize(1);
        assertThat(open.get(0).get("text").asText()).isEqualTo("Wine service course");
        // Invisible to a manager of another branch
        assertThat(json(getJson("/hr/training/recommendations", kumasiManager))).isEmpty();

        String courseId = createCourse(course("Wine service", null, accra.getId()), hr);
        postJson("/hr/training/recommendations/" + open.get(0).get("id").asText() + "/assign", Map.of("courseId", courseId), hr)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ASSIGNED"))
                .andExpect(jsonPath("$.courseTitle").value("Wine service"));
        postJson("/hr/training/recommendations/" + open.get(0).get("id").asText() + "/dismiss", Map.of(), hr).andExpect(status().isConflict());

        JsonNode detail = json(getJson("/hr/training/courses/" + courseId, hr));
        assertThat(detail.at("/enrollments/0/source").asText()).isEqualTo("RECOMMENDED");
        assertThat(detail.at("/enrollments/0/recommendationId").asText()).isEqualTo(open.get(0).get("id").asText());
    }
}
