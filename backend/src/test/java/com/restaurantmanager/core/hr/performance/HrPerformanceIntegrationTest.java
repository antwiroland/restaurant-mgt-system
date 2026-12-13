package com.restaurantmanager.core.hr.performance;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.HrIntegrationTestSupport;
import com.restaurantmanager.core.hr.access.HrPermission;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HrPerformanceIntegrationTest extends HrIntegrationTestSupport {
    private BranchEntity accra;
    private BranchEntity kumasi;
    private UserEntity hr;
    private UserEntity managerUser;
    private UserEntity cashierUser;
    private UserEntity kumasiManager;
    private UUID managerEmployee;
    private UUID kofiEmployee;

    @BeforeEach
    void setUpData() throws Exception {
        accra = branch("ACC");
        kumasi = branch("KSI");
        hr = staff("HR Officer", Role.HR, null);
        managerUser = staff("Accra Manager", Role.MANAGER, accra);
        cashierUser = staff("Kofi Cashier", Role.CASHIER, accra);
        kumasiManager = staff("Kumasi Manager", Role.MANAGER, kumasi);
        grant(kumasiManager, HrPermission.PERFORMANCE_MANAGE);

        Map<String, Object> mgr = employeeBody("Yaw", "Owusu", accra);
        mgr.put("userId", managerUser.getId());
        managerEmployee = UUID.fromString(json(postJson("/hr/employees", mgr, hr).andExpect(status().isCreated())).at("/summary/id").asText());
        Map<String, Object> kofi = employeeBody("Kofi", "Boateng", accra);
        kofi.put("userId", cashierUser.getId());
        kofi.put("reportingManagerId", managerEmployee);
        kofiEmployee = UUID.fromString(json(postJson("/hr/employees", kofi, hr).andExpect(status().isCreated())).at("/summary/id").asText());
    }

    private JsonNode template() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "Front of house");
        body.put("scaleMin", 1);
        body.put("scaleMax", 5);
        body.put("criteria", List.of(
                Map.of("name", "Guest service", "weight", 2),
                Map.of("name", "Punctuality", "weight", 1)));
        return json(postJson("/hr/performance/templates", body, hr).andExpect(status().isCreated()));
    }

    private JsonNode cycle(String templateId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "H2 2026");
        body.put("templateId", templateId);
        body.put("periodStart", "2026-07-01");
        body.put("periodEnd", "2026-12-31");
        body.put("selfDue", LocalDate.now().plusDays(5).toString());
        body.put("reviewDue", LocalDate.now().plusDays(10).toString());
        body.put("selfAssessment", true);
        return json(postJson("/hr/performance/cycles", body, hr).andExpect(status().isCreated()));
    }

    private Map<String, Object> ratings(JsonNode criteria, int first, int second, boolean submit) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ratings", List.of(
                Map.of("criterionId", criteria.get(0).get("id").asText(), "rating", first),
                Map.of("criterionId", criteria.get(1).get("id").asText(), "rating", second)));
        body.put("strengths", "Warm with guests");
        body.put("trainingRecommendations", "Advanced POS");
        body.put("submit", submit);
        return body;
    }

    @Test
    void fullCycle_weightedScores_finaliseAndRelease() throws Exception {
        JsonNode template = template();
        JsonNode criteria = template.get("criteria");
        String cycleId = cycle(template.get("id").asText()).at("/cycle/id").asText();

        JsonNode detail = json(postJson("/hr/performance/cycles/" + cycleId + "/participants", Map.of("branchIds", List.of(accra.getId())), hr)
                .andExpect(status().isOk()));
        assertThat(detail.get("reviews")).hasSize(2);
        postJson("/hr/performance/cycles/" + cycleId + "/open", Map.of(), hr).andExpect(status().isOk());

        // The manager sees their evaluation of Kofi (and their own self-assessment, as they are in the cycle too)
        JsonNode assigned = json(getJson("/hr/performance/my-evaluations", managerUser).andExpect(status().isOk()));
        assertThat(assigned).hasSize(2);
        JsonNode ofKofi = null;
        for (JsonNode a : assigned) if (a.get("kind").asText().equals("MANAGER")) ofKofi = a;
        assertThat(ofKofi).isNotNull();
        assertThat(ofKofi.get("employeeName").asText()).contains("Kofi");
        String managerEval = ofKofi.get("evaluationId").asText();

        // Missing a rating → cannot submit; another user cannot fill it in
        Map<String, Object> partial = new LinkedHashMap<>(ratings(criteria, 5, 2, true));
        partial.put("ratings", List.of(Map.of("criterionId", criteria.get(0).get("id").asText(), "rating", 5)));
        putJson("/hr/performance/evaluations/" + managerEval, partial, managerUser).andExpect(status().isBadRequest());
        putJson("/hr/performance/evaluations/" + managerEval, ratings(criteria, 5, 2, true), cashierUser).andExpect(status().isForbidden());
        putJson("/hr/performance/evaluations/" + managerEval, ratings(criteria, 9, 2, true), managerUser).andExpect(status().isBadRequest());

        // Draft first, then submit: (5×2 + 2×1) / 3 = 4.00
        putJson("/hr/performance/evaluations/" + managerEval, ratings(criteria, 4, 2, false), managerUser)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        putJson("/hr/performance/evaluations/" + managerEval, ratings(criteria, 5, 2, true), managerUser)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.weightedScore").value(4.00));
        putJson("/hr/performance/evaluations/" + managerEval, ratings(criteria, 1, 1, true), managerUser).andExpect(status().isConflict());

        // Kofi's self-assessment: 5.00, which must not count towards the overall score
        JsonNode mine = json(getJson("/hr/performance/my-evaluations", cashierUser));
        String selfEval = mine.get(0).get("evaluationId").asText();
        assertThat(mine.get(0).get("kind").asText()).isEqualTo("SELF");
        putJson("/hr/performance/evaluations/" + selfEval, ratings(criteria, 5, 5, true), cashierUser).andExpect(status().isOk());

        String kofiReview = reviewOf(cycleId, "Kofi");
        getJson("/hr/performance/reviews/" + kofiReview, hr).andExpect(jsonPath("$.status").value("SUBMITTED"));
        // Not visible to Kofi before release
        assertThat(json(getJson("/hr/performance/my-reviews", cashierUser))).isEmpty();
        postJson("/hr/performance/reviews/" + kofiReview + "/release", Map.of(), hr).andExpect(status().isConflict());

        postJson("/hr/performance/reviews/" + kofiReview + "/finalize",
                Map.of("recommendations", "Lead the new-starter induction", "developmentObjectives", "Shift lead by Q2", "hrComments", "Private note"), hr)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallScore").value(4.00))
                .andExpect(jsonPath("$.ratingLabel").value("Exceeds expectations"))
                .andExpect(jsonPath("$.status").value("REVIEWED"));
        postJson("/hr/performance/reviews/" + kofiReview + "/release", Map.of(), hr)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));

        JsonNode released = json(getJson("/hr/performance/my-reviews", cashierUser).andExpect(status().isOk()));
        assertThat(released).hasSize(1);
        assertThat(released.get(0).get("overallScore").asDouble()).isEqualTo(4.0);
        assertThat(released.get(0).get("hrComments").isNull()).isTrue();
        assertThat(released.get(0).get("evaluations")).hasSize(2);

        // History, dashboard and export
        JsonNode history = json(getJson("/hr/performance/employees/" + kofiEmployee + "/history", hr).andExpect(status().isOk()));
        assertThat(history.get(0).get("reviewers").asText()).isEqualTo("Accra Manager");
        assertThat(history.get(0).get("developmentObjectives").asText()).isEqualTo("Shift lead by Q2");
        getJson("/hr/performance/dashboard?cycleId=" + cycleId, hr).andExpect(status().isOk())
                .andExpect(jsonPath("$.averageScore").value(4.00))
                .andExpect(jsonPath("$.byStatus.COMPLETED").value(1))
                .andExpect(jsonPath("$.trend[0].averageScore").value(4.00));
        String csv = getJson("/hr/performance/cycles/" + cycleId + "/export", hr).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(csv).contains("Kofi").contains("4.00").contains("Exceeds expectations");

        assertThat(auditLogRepository.findAll()).anyMatch(a -> a.getAction() == AuditAction.HR_PERFORMANCE_REVIEW_RELEASED);
        assertThat(auditLogRepository.findAll()).anyMatch(a -> a.getAction() == AuditAction.HR_PERFORMANCE_EVALUATION_SUBMITTED);
    }

    @Test
    void finalise_needsManagerOrSupervisorEvaluation() throws Exception {
        JsonNode template = template();
        String cycleId = cycle(template.get("id").asText()).at("/cycle/id").asText();
        postJson("/hr/performance/cycles/" + cycleId + "/participants", Map.of("employeeIds", List.of(kofiEmployee)), hr).andExpect(status().isOk());
        postJson("/hr/performance/cycles/" + cycleId + "/open", Map.of(), hr).andExpect(status().isOk());
        String review = reviewOf(cycleId, "Kofi");
        postJson("/hr/performance/reviews/" + review + "/finalize", Map.of(), hr).andExpect(status().isBadRequest());
    }

    @Test
    void permissionsAndBranchIsolation() throws Exception {
        JsonNode template = template();
        String cycleId = cycle(template.get("id").asText()).at("/cycle/id").asText();
        postJson("/hr/performance/cycles/" + cycleId + "/participants", Map.of("employeeIds", List.of(kofiEmployee)), hr).andExpect(status().isOk());
        String review = reviewOf(cycleId, "Kofi");

        // No performance permission: refused
        getJson("/hr/performance/cycles", cashierUser).andExpect(status().isForbidden());
        getJson("/hr/performance/cycles", managerUser).andExpect(status().isForbidden());
        // Kumasi manager with the permission: sees the cycle but not the Accra review, and cannot add Accra staff
        JsonNode kumasiView = json(getJson("/hr/performance/cycles/" + cycleId, kumasiManager).andExpect(status().isOk()));
        assertThat(kumasiView.get("reviews")).isEmpty();
        getJson("/hr/performance/reviews/" + review, kumasiManager).andExpect(status().isNotFound());
        postJson("/hr/performance/cycles/" + cycleId + "/participants", Map.of("employeeIds", List.of(managerEmployee)), kumasiManager)
                .andExpect(status().isForbidden());

        // Peer reviews are off for this cycle; self is added automatically, not by hand
        postJson("/hr/performance/reviews/" + review + "/evaluators", Map.of("userId", hr.getId(), "kind", "PEER"), hr).andExpect(status().isBadRequest());
        postJson("/hr/performance/reviews/" + review + "/evaluators", Map.of("userId", cashierUser.getId(), "kind", "SUPERVISOR"), hr).andExpect(status().isBadRequest());
        postJson("/hr/performance/reviews/" + review + "/evaluators", Map.of("userId", hr.getId(), "kind", "SUPERVISOR"), hr)
                .andExpect(status().isOk()).andExpect(jsonPath("$.evaluations.length()").value(3));
    }

    @Test
    void templateInUse_cannotChangeCriteria() throws Exception {
        JsonNode template = template();
        cycle(template.get("id").asText());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "Front of house");
        body.put("scaleMin", 1);
        body.put("scaleMax", 5);
        body.put("criteria", List.of(Map.of("name", "Guest service", "weight", 3), Map.of("name", "Punctuality", "weight", 1)));
        putJson("/hr/performance/templates/" + template.get("id").asText(), body, hr).andExpect(status().isConflict());
        body.put("name", "Front of house (2026)");
        body.put("criteria", List.of(Map.of("name", "Guest service", "weight", 2), Map.of("name", "Punctuality", "weight", 1)));
        putJson("/hr/performance/templates/" + template.get("id").asText(), body, hr)
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Front of house (2026)"));
    }

    private String reviewOf(String cycleId, String namePart) throws Exception {
        for (JsonNode row : json(getJson("/hr/performance/cycles/" + cycleId, hr)).get("reviews")) {
            if (row.get("employeeName").asText().contains(namePart)) return row.get("id").asText();
        }
        throw new AssertionError("No review for " + namePart);
    }
}
