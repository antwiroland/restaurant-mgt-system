package com.restaurantmanager.core.hr.performance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Score arithmetic for performance reviews.
 *
 * <ul>
 *   <li>Evaluation score: weighted mean of its criterion ratings, {@code Σ(rating × weight) / Σ(weight)}, on the template's scale.</li>
 *   <li>Overall review score: mean of the submitted MANAGER and SUPERVISOR evaluation scores. Self and peer evaluations
 *       are shown to HR but do not count, so an employee cannot raise their own score.</li>
 *   <li>Rating label: where the overall score sits on the scale, as a share of (max − min).</li>
 * </ul>
 */
public final class PerformanceScoring {
    private PerformanceScoring() {}

    public static BigDecimal weightedScore(Map<UUID, Integer> ratings, List<ReviewCriterionEntity> criteria) {
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal weights = BigDecimal.ZERO;
        for (ReviewCriterionEntity criterion : criteria) {
            Integer rating = ratings.get(criterion.getId());
            if (rating == null) {
                throw new IllegalArgumentException("Missing rating for " + criterion.getName());
            }
            total = total.add(criterion.getWeight().multiply(BigDecimal.valueOf(rating)));
            weights = weights.add(criterion.getWeight());
        }
        if (weights.signum() == 0) {
            throw new IllegalArgumentException("The template has no criteria");
        }
        return total.divide(weights, 2, RoundingMode.HALF_UP);
    }

    /** Mean of submitted manager and supervisor scores; null when none has been submitted. */
    public static BigDecimal overallScore(Collection<ReviewEvaluationEntity> evaluations) {
        List<BigDecimal> scores = evaluations.stream()
                .filter(e -> e.getStatus() == EvaluationStatus.SUBMITTED && e.getWeightedScore() != null)
                .filter(e -> e.getKind() == EvaluationKind.MANAGER || e.getKind() == EvaluationKind.SUPERVISOR)
                .map(ReviewEvaluationEntity::getWeightedScore)
                .toList();
        if (scores.isEmpty()) {
            return null;
        }
        return scores.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(scores.size()), 2, RoundingMode.HALF_UP);
    }

    public static String ratingLabel(BigDecimal score, int scaleMin, int scaleMax) {
        if (score == null) {
            return null;
        }
        double share = (score.doubleValue() - scaleMin) / (scaleMax - scaleMin);
        if (share >= 0.875) return "Outstanding";
        if (share >= 0.70) return "Exceeds expectations";
        if (share >= 0.45) return "Meets expectations";
        if (share >= 0.25) return "Needs improvement";
        return "Unsatisfactory";
    }

    /** Review status from its evaluations, before HR finalises it. */
    public static ReviewStatus progress(Collection<ReviewEvaluationEntity> evaluations) {
        if (evaluations.isEmpty()) {
            return ReviewStatus.PENDING;
        }
        long submitted = evaluations.stream().filter(e -> e.getStatus() == EvaluationStatus.SUBMITTED).count();
        if (submitted == 0) return ReviewStatus.PENDING;
        return submitted == evaluations.size() ? ReviewStatus.SUBMITTED : ReviewStatus.IN_PROGRESS;
    }
}
