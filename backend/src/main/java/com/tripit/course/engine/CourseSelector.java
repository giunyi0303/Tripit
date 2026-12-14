package com.tripit.course.engine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 다양성 감점을 적용해 최종 코스를 고른다 (노션 3장).
 * 1등부터 순서대로, 이미 뽑힌 코스와 겹치는 상품 비율 × 감점 가중치를 빼서 다음 코스를 고른다.
 */
public class CourseSelector {

    private final double diversityPenalty;

    public CourseSelector(double diversityPenalty) {
        this.diversityPenalty = diversityPenalty;
    }

    public List<Selected> select(List<CourseCandidate> candidates, int count) {
        List<Selected> selected = new ArrayList<>();
        Set<Long> usedProducts = new HashSet<>();
        Set<String> usedKeys = new HashSet<>();

        while (selected.size() < count) {
            CourseCandidate best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (CourseCandidate c : candidates) {
                if (usedKeys.contains(key(c))) {
                    continue;
                }
                double adjusted = c.score() - diversityPenalty * overlapRatio(c, usedProducts);
                if (adjusted > bestScore) {
                    best = c;
                    bestScore = adjusted;
                }
            }
            if (best == null) {
                break;
            }
            selected.add(new Selected(best, bestScore));
            usedProducts.addAll(best.productIds());
            usedKeys.add(key(best));
        }
        return selected;
    }

    private static double overlapRatio(CourseCandidate c, Set<Long> usedProducts) {
        if (usedProducts.isEmpty() || c.products().isEmpty()) {
            return 0;
        }
        long overlap = c.productIds().stream().filter(usedProducts::contains).count();
        return (double) overlap / c.products().size();
    }

    private static String key(CourseCandidate c) {
        return c.key();
    }

    /**
     * @param finalScore 다양성 감점을 반영한 점수 (순위 결정 기준)
     */
    public record Selected(CourseCandidate course, double finalScore) {
    }
}
