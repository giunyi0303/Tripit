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
        return select(candidates, count, List.of());
    }

    /** 목적으로 고를 때도 점수가 1위의 이 비율 이상인 코스만 본다. 목적만 보면 숙소 없는 코스가 "이동 최소"가 된다 */
    static final double PURPOSE_SCORE_FLOOR = 0.85;

    /**
     * 자리마다 목적을 하나씩 붙여 고른다. 목적이 있는 자리는 점수가 1위의 85% 이상인 코스 중에서, 그 목적에 맞는 정도 70%
     * (그 코스들 안에서 0~1로 맞춤)와 점수 30%를 더해 고르고, 겹치는 상품 감점은 똑같이 뺀다.
     * 목적이 없는 자리(BEST 포함)나 그런 코스가 남지 않으면 점수만 본다.
     */
    public List<Selected> select(List<CourseCandidate> candidates, int count, List<CoursePurpose> purposes) {
        List<Selected> selected = new ArrayList<>();
        Set<Long> usedProducts = new HashSet<>();
        Set<String> usedKeys = new HashSet<>();

        while (selected.size() < count) {
            CoursePurpose purpose = selected.size() < purposes.size() ? purposes.get(selected.size()) : null;
            double top = candidates.stream().mapToDouble(CourseCandidate::score).max().orElse(0);
            double floor = top > 0 ? top * PURPOSE_SCORE_FLOOR : top;
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            boolean eligibleLeft = false;
            if (purpose != null && purpose != CoursePurpose.BEST) {
                for (CourseCandidate c : candidates) {
                    if (c.score() < floor) {
                        continue;
                    }
                    double k = purpose.key(c.metrics());
                    min = Math.min(min, k);
                    max = Math.max(max, k);
                    eligibleLeft |= !usedKeys.contains(key(c));
                }
            }
            boolean byPurpose = eligibleLeft && max > min;
            CourseCandidate best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            double bestRank = Double.NEGATIVE_INFINITY;
            for (CourseCandidate c : candidates) {
                if (usedKeys.contains(key(c)) || byPurpose && c.score() < floor) {
                    continue;
                }
                double adjusted = c.score() - diversityPenalty * overlapRatio(c, usedProducts);
                double rank = byPurpose
                        ? 0.3 * c.score() + 0.7 * (purpose.key(c.metrics()) - min) / (max - min)
                                - diversityPenalty * overlapRatio(c, usedProducts)
                        : adjusted;
                if (rank > bestRank) {
                    best = c;
                    bestScore = adjusted;
                    bestRank = rank;
                }
            }
            if (best == null) {
                break;
            }
            selected.add(new Selected(best, bestScore, purpose));
            usedProducts.addAll(best.productIds());
            usedKeys.add(key(best));
        }
        return purposes.isEmpty() ? selected : relabel(selected, purposes);
    }

    /**
     * 고른 코스들에 목적 이름을 다시 나눠 붙인다. 뒤 자리는 앞에서 고르고 남은 코스 중에서 골라서, 그대로 두면 1번 코스가 더 여유로운데
     * 2번에 "여유로운 코스"가 붙을 수 있다. 고른 코스 안에서 목적마다 맞는 정도를 0~1로 맞추고, 합이 가장 큰 짝을 찾아 목적 순서대로
     * 코스를 놓는다. 합이 같으면 원래 짝을 둔다.
     */
    private static List<Selected> relabel(List<Selected> selected, List<CoursePurpose> purposes) {
        int n = Math.min(selected.size(), purposes.size());
        if (n < 2) {
            return selected;
        }
        double[][] fit = new double[n][n]; // [목적][코스]
        for (int p = 0; p < n; p++) {
            double[] keys = new double[n];
            for (int c = 0; c < n; c++) {
                CourseCandidate course = selected.get(c).course();
                keys[c] = purposes.get(p) == CoursePurpose.BEST || course.metrics() == null ? course.score()
                        : purposes.get(p).key(course.metrics());
            }
            double min = java.util.Arrays.stream(keys).min().orElse(0);
            double max = java.util.Arrays.stream(keys).max().orElse(0);
            for (int c = 0; c < n; c++) {
                fit[p][c] = max > min ? (keys[c] - min) / (max - min) : 0.5;
            }
        }
        int[] best = new int[n];
        for (int i = 0; i < n; i++) {
            best[i] = i;
        }
        double[] bestSum = {sum(fit, best)};
        permute(new int[n], new boolean[n], 0, fit, best, bestSum);
        List<Selected> result = new ArrayList<>();
        for (int p = 0; p < n; p++) {
            Selected s = selected.get(best[p]);
            result.add(new Selected(s.course(), s.finalScore(), purposes.get(p)));
        }
        result.addAll(selected.subList(n, selected.size()));
        return result;
    }

    private static void permute(int[] current, boolean[] used, int depth, double[][] fit, int[] best, double[] bestSum) {
        if (depth == current.length) {
            double s = sum(fit, current);
            if (s > bestSum[0] + 1e-9) {
                bestSum[0] = s;
                System.arraycopy(current, 0, best, 0, current.length);
            }
            return;
        }
        for (int c = 0; c < current.length; c++) {
            if (!used[c]) {
                used[c] = true;
                current[depth] = c;
                permute(current, used, depth + 1, fit, best, bestSum);
                used[c] = false;
            }
        }
    }

    private static double sum(double[][] fit, int[] assignment) {
        double s = 0;
        for (int p = 0; p < assignment.length; p++) {
            s += fit[p][assignment[p]];
        }
        return s;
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
     * @param finalScore 다양성 감점을 반영한 점수. 목적별로 고르면 순서와 다를 수 있다
     * @param purpose 이 자리의 목적. 목적 없이 골랐으면 null
     */
    public record Selected(CourseCandidate course, double finalScore, CoursePurpose purpose) {

        public Selected(CourseCandidate course, double finalScore) {
            this(course, finalScore, null);
        }
    }
}
