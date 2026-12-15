package com.tripit.course.engine;

import com.tripit.course.CourseProperties;

/**
 * 코스 점수.
 * <pre>
 * 양의 항목 = 할인율, 밤 커버율, 낮 일정 커버율, 구성 적정도, 예산 여유, 선호 일치 (가중 평균 후 양의 가중치 합으로 환산)
 * 감점     = 이동 부담 (하루 평균 이동시간 ÷ 3시간, 최대 1)
 * 가산점   = 사용일 임박 (사용일이 가까운 매물일수록 1에 가까움). 양도 매물은 사용일이 지나면 팔 수 없어서다
 * </pre>
 * 당일 여행이면 밤 커버율을, 선호가 없으면 선호 항목을 빼고 나머지 가중치를 재정규화한다 (노션 10장).
 * 다양성 감점은 코스 하나로는 정할 수 없어 CourseSelector에서 적용한다.
 */
public class CourseScorer {

    private final CourseProperties.Score w;

    public CourseScorer(CourseProperties.Score weights) {
        this.w = weights;
    }

    public double score(CourseMetrics m) {
        double discount = m.totalOriginPrice() <= 0 ? 0 : clamp01(1 - (double) m.totalPrice() / m.totalOriginPrice());
        double dayCoverage = m.tripDays() <= 0 ? 0 : clamp01((double) m.activityDays() / m.tripDays());
        double itemFit = itemFit(m.itemCount());
        double budgetSlack = m.budget() <= 0 ? 0 : clamp01(1 - (double) m.totalPrice() / m.budget());

        double weightSum = w.discount() + w.dayCoverage() + w.itemCount() + w.budgetSlack();
        double weighted = w.discount() * discount
                + w.dayCoverage() * dayCoverage
                + w.itemCount() * itemFit
                + w.budgetSlack() * budgetSlack;
        if (m.tripNights() > 0) {
            double nightCoverage = clamp01((double) m.coveredNights() / m.tripNights());
            weightSum += w.nightCoverage();
            weighted += w.nightCoverage() * nightCoverage;
        }
        if (m.preferenceRatio() != null) {
            weightSum += w.preference();
            weighted += w.preference() * preferenceFit(m);
        }
        double positive = weightSum == 0 ? 0 : weighted / weightSum * allPositiveWeights();

        double travelBurden = Math.min(1, m.avgDailyTravelMinutes() / w.maxDailyTravelMinutes());
        double urgency = m.urgencyRatio() == null ? 0 : w.urgency() * clamp01(m.urgencyRatio());
        return positive - w.travelPenalty() * travelBurden + urgency;
    }

    /** 선호 점수: 선호와 맞는 매물 비율과 취향 충족률을 preferenceCoverage 몫으로 섞는다. */
    double preferenceFit(CourseMetrics m) {
        double ratio = clamp01(m.preferenceRatio());
        if (m.preferenceCoverage() == null) {
            return ratio;
        }
        return (1 - w.preferenceCoverage()) * ratio + w.preferenceCoverage() * clamp01(m.preferenceCoverage());
    }

    /** 사용일까지 남은 날짜로 본 임박 정도. 오늘이면 1, urgencyDays일 이상 남으면 0. */
    public double urgencyOf(long daysLeft) {
        return clamp01(1 - (double) daysLeft / w.urgencyDays());
    }

    /** 상품 수가 목표(기본 3)면 1, 하나 멀어질 때마다 1/목표씩 줄어든다. 3개 기준: 1개 0.33, 2개 0.67, 4개 0.67, 6개 0. */
    double itemFit(int itemCount) {
        int target = w.targetItemCount();
        return clamp01(1 - (double) Math.abs(itemCount - target) / target);
    }

    private double allPositiveWeights() {
        return w.discount() + w.nightCoverage() + w.dayCoverage() + w.itemCount() + w.budgetSlack() + w.preference();
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
