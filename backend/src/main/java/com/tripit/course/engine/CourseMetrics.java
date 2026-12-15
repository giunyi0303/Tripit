package com.tripit.course.engine;

/**
 * 점수 계산에 필요한 코스 수치.
 *
 * @param tripDays 여행 일수 (박 수 + 1)
 * @param activityDays 체험·입장권이 하나 이상 있는 날 수
 * @param itemCount 코스에 담긴 상품 수
 * @param preferenceRatio 선호 태그와 맞는 상품 비율. 요청에 선호가 없으면 null (가중치에서 제외)
 * @param urgencyRatio 사용일이 가까운 정도의 매물 평균 (0~1). 기준일이 없으면 null (가산점 없음)
 * @param preferenceCoverage 요청한 서로 다른 선호 태그 중 코스의 매물이 하나라도 채운 비율. 모르면 null (매물 비율만 씀)
 */
public record CourseMetrics(
        int totalPrice,
        int totalOriginPrice,
        int budget,
        int tripNights,
        int coveredNights,
        int tripDays,
        int activityDays,
        int itemCount,
        double avgDailyTravelMinutes,
        Double preferenceRatio,
        Double urgencyRatio,
        Double preferenceCoverage
) {

    public CourseMetrics(int totalPrice, int totalOriginPrice, int budget, int tripNights, int coveredNights, int tripDays,
                         int activityDays, int itemCount, double avgDailyTravelMinutes, Double preferenceRatio,
                         Double urgencyRatio) {
        this(totalPrice, totalOriginPrice, budget, tripNights, coveredNights, tripDays, activityDays, itemCount,
                avgDailyTravelMinutes, preferenceRatio, urgencyRatio, null);
    }

    public CourseMetrics(int totalPrice, int totalOriginPrice, int budget, int tripNights, int coveredNights, int tripDays,
                         int activityDays, int itemCount, double avgDailyTravelMinutes, Double preferenceRatio) {
        this(totalPrice, totalOriginPrice, budget, tripNights, coveredNights, tripDays, activityDays, itemCount,
                avgDailyTravelMinutes, preferenceRatio, null);
    }
}
