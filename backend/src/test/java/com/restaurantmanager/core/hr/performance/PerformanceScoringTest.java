package com.restaurantmanager.core.hr.performance;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PerformanceScoringTest {
    private static ReviewCriterionEntity criterion(String name, String weight) {
        ReviewCriterionEntity c = new ReviewCriterionEntity();
        c.setName(name);
        c.setWeight(new BigDecimal(weight));
        org.springframework.test.util.ReflectionTestUtils.setField(c, "id", UUID.randomUUID());
        return c;
    }

    private static ReviewEvaluationEntity evaluation(EvaluationKind kind, String score) {
        ReviewEvaluationEntity e = new ReviewEvaluationEntity();
        e.setKind(kind);
        e.setStatus(score == null ? EvaluationStatus.PENDING : EvaluationStatus.SUBMITTED);
        e.setWeightedScore(score == null ? null : new BigDecimal(score));
        return e;
    }

    @Test
    void weightedScore_isWeightedMean() {
        ReviewCriterionEntity a = criterion("A", "3");
        ReviewCriterionEntity b = criterion("B", "1");
        assertThat(PerformanceScoring.weightedScore(Map.of(a.getId(), 4, b.getId(), 2), List.of(a, b))).isEqualByComparingTo("3.50");
    }

    @Test
    void weightedScore_missingRating_fails() {
        ReviewCriterionEntity a = criterion("A", "1");
        ReviewCriterionEntity b = criterion("B", "1");
        assertThatThrownBy(() -> PerformanceScoring.weightedScore(Map.of(a.getId(), 4), List.of(a, b)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void overall_averagesManagerAndSupervisor_ignoresSelfPeerAndPending() {
        assertThat(PerformanceScoring.overallScore(List.of(
                evaluation(EvaluationKind.MANAGER, "4.00"), evaluation(EvaluationKind.SUPERVISOR, "3.00"),
                evaluation(EvaluationKind.SELF, "5.00"), evaluation(EvaluationKind.PEER, "1.00"),
                evaluation(EvaluationKind.SUPERVISOR, null)))).isEqualByComparingTo("3.50");
        assertThat(PerformanceScoring.overallScore(List.of(evaluation(EvaluationKind.SELF, "5.00")))).isNull();
    }

    @Test
    void ratingLabels_followTheScale() {
        assertThat(PerformanceScoring.ratingLabel(new BigDecimal("4.60"), 1, 5)).isEqualTo("Outstanding");
        assertThat(PerformanceScoring.ratingLabel(new BigDecimal("4.00"), 1, 5)).isEqualTo("Exceeds expectations");
        assertThat(PerformanceScoring.ratingLabel(new BigDecimal("3.00"), 1, 5)).isEqualTo("Meets expectations");
        assertThat(PerformanceScoring.ratingLabel(new BigDecimal("2.00"), 1, 5)).isEqualTo("Needs improvement");
        assertThat(PerformanceScoring.ratingLabel(new BigDecimal("1.50"), 1, 5)).isEqualTo("Unsatisfactory");
        assertThat(PerformanceScoring.ratingLabel(new BigDecimal("8.00"), 0, 10)).isEqualTo("Exceeds expectations");
    }

    @Test
    void progress_tracksSubmissions() {
        assertThat(PerformanceScoring.progress(List.of())).isEqualTo(ReviewStatus.PENDING);
        assertThat(PerformanceScoring.progress(List.of(evaluation(EvaluationKind.MANAGER, null)))).isEqualTo(ReviewStatus.PENDING);
        assertThat(PerformanceScoring.progress(List.of(evaluation(EvaluationKind.MANAGER, "3"), evaluation(EvaluationKind.SELF, null))))
                .isEqualTo(ReviewStatus.IN_PROGRESS);
        assertThat(PerformanceScoring.progress(List.of(evaluation(EvaluationKind.MANAGER, "3")))).isEqualTo(ReviewStatus.SUBMITTED);
    }
}
