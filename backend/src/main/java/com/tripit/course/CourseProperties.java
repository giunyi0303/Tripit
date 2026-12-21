package com.tripit.course;

import com.tripit.condition.CourseConditions;
import java.time.Duration;
import java.time.LocalTime;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 조합 엔진 설정. 가중치를 코드 상수 대신 application.properties로 빼서 시드 데이터를 보고 재배포 없이 조정한다 (노션 16장).
 *
 * @param eveningEnd 숙소에 체크인한 뒤에도 이 시각까지는 체험을 넣을 수 있다
 */
@ConfigurationProperties("tripit.course")
public record CourseProperties(
        int candidateLimit,
        int anyRegionTopN,
        int maxNodes,
        int topK,
        int courseCount,
        int maxTripNights,
        int maxActivitiesPerDay,
        double maxDailyDistanceKm,
        double travelSpeedKmh,
        double detourFactor,
        String defaultCheckIn,
        String defaultCheckOut,
        LocalTime eveningEnd,
        ResultCache resultCache,
        Score score
) {

    public CourseProperties {
        defaultCheckIn = defaultCheckIn == null ? "15:00" : defaultCheckIn;
        defaultCheckOut = defaultCheckOut == null ? "11:00" : defaultCheckOut;
        eveningEnd = eveningEnd == null ? LocalTime.of(22, 0) : eveningEnd;
        resultCache = resultCache == null ? new ResultCache(Duration.ofHours(1), 5000) : resultCache;
        score = score == null ? Score.defaults() : score;
    }

    public static CourseProperties defaults() {
        return new CourseProperties(30, 3, 200_000, 200, 3, 14, 2, 60, 40, 1.3,
                "15:00", "11:00", null, null, Score.defaults());
    }

    /**
     * 일정 밀도에 맞춘 설정. 여유롭게(RELAXED)는 하루 체험 1개와 이동 감점 2배, 알차게(PACKED)는 하루 체험 3개와
     * 목표 매물 수 4개. 그 밖에는 그대로 돌려준다.
     */
    public CourseProperties forPace(String pace) {
        if (CourseConditions.RELAXED.equals(pace)) {
            return withActivitiesAndScore(1, score.withTravelAndItems(score.travelPenalty() * 2, score.targetItemCount()));
        }
        if (CourseConditions.PACKED.equals(pace)) {
            return withActivitiesAndScore(Math.max(3, maxActivitiesPerDay),
                    score.withTravelAndItems(score.travelPenalty(), score.targetItemCount() + 1));
        }
        return this;
    }

    /** 여행 스타일에 맞춘 점수 가중치. 스타일이 없으면 그대로. */
    public CourseProperties forStyle(String style) {
        return style == null ? this : withActivitiesAndScore(maxActivitiesPerDay, score.forStyle(style));
    }

    private CourseProperties withActivitiesAndScore(int activities, Score newScore) {
        return new CourseProperties(candidateLimit, anyRegionTopN, maxNodes, topK, courseCount, maxTripNights, activities,
                maxDailyDistanceKm, travelSpeedKmh, detourFactor, defaultCheckIn, defaultCheckOut, eveningEnd, resultCache,
                newScore);
    }

    public LocalTime checkInTime() {
        return LocalTime.parse(defaultCheckIn);
    }

    public LocalTime checkOutTime() {
        return LocalTime.parse(defaultCheckOut);
    }

    public record ResultCache(Duration ttl, long maxSize) {
    }

    /**
     * 코스 점수 가중치. 노션 3장 공식에 두 항목을 더했다.
     * <ul>
     *   <li>dayCoverage(낮 일정 커버율): 체험·입장권이 있는 날 수 ÷ 전체 일수. 숙소만 있는 코스가 1등이 되는 것을 막는다.</li>
     *   <li>itemCount(구성 적정도): 상품 수가 targetItemCount(기본 3)에 가까울수록 높다.</li>
     * </ul>
     * 양의 가중치(discount ~ preference) 합은 1.0이 되게 맞췄다.
     */
    /**
     * @param urgency 사용일 임박 가산점의 가중치. 0이면 쓰지 않는다
     * @param urgencyDays 사용일까지 이 날짜 이상 남은 매물은 가산점이 없다
     */
    public record Score(double discount, double nightCoverage, double dayCoverage, double itemCount,
                        double budgetSlack, double preference, double travelPenalty, double diversityPenalty,
                        double maxDailyTravelMinutes, int targetItemCount, double urgency, int urgencyDays,
                        double preferenceCoverage) {

        public Score {
            preferenceCoverage = Math.max(0, Math.min(1, preferenceCoverage));
            targetItemCount = targetItemCount <= 0 ? 3 : targetItemCount;
            urgencyDays = urgencyDays <= 0 ? 7 : urgencyDays;
        }

        public static Score defaults() {
            return new Score(0.30, 0.20, 0.20, 0.15, 0.05, 0.10, 0.20, 0.30, 180, 3, 0, 7, 0.7);
        }

        public Score withTravelAndItems(double newTravelPenalty, int newTargetItemCount) {
            return new Score(discount, nightCoverage, dayCoverage, itemCount, budgetSlack, preference, newTravelPenalty,
                    diversityPenalty, maxDailyTravelMinutes, newTargetItemCount, urgency, urgencyDays, preferenceCoverage);
        }

        /**
         * 여행 스타일별 가중치 (실험용 초기값). 양의 가중치 합은 1.0이고, 다양성 감점·임박 가산점·이동 상한은 그대로 둔다.
         * <ul>
         *   <li>VALUE(가성비): 할인율과 예산 여유를 크게 본다</li>
         *   <li>REST(휴양): 숙박 충족과 취향을 크게 보고 이동 감점을 두 배로</li>
         *   <li>ACTIVE(액티비티): 낮 일정 충족과 매물 수를 크게 보고 이동 감점을 줄인다</li>
         * </ul>
         */
        public Score forStyle(String style) {
            return switch (style) {
                case CourseConditions.VALUE -> withWeights(0.35, 0.15, 0.10, 0.10, 0.20, 0.10, 0.15);
                case CourseConditions.REST -> withWeights(0.10, 0.30, 0.05, 0.10, 0.15, 0.30, 0.40);
                case CourseConditions.ACTIVE -> withWeights(0.15, 0.15, 0.30, 0.15, 0.05, 0.20, 0.10);
                default -> this;
            };
        }

        private Score withWeights(double newDiscount, double newNightCoverage, double newDayCoverage, double newItemCount,
                                  double newBudgetSlack, double newPreference, double newTravelPenalty) {
            return new Score(newDiscount, newNightCoverage, newDayCoverage, newItemCount, newBudgetSlack, newPreference,
                    newTravelPenalty, diversityPenalty, maxDailyTravelMinutes, targetItemCount, urgency, urgencyDays,
                    preferenceCoverage);
        }

        public Score withUrgency(double weight) {
            return new Score(discount, nightCoverage, dayCoverage, itemCount, budgetSlack, preference, travelPenalty,
                    diversityPenalty, maxDailyTravelMinutes, targetItemCount, weight, urgencyDays, preferenceCoverage);
        }

        /**
         * 선호 점수 중 취향 충족률(요청한 서로 다른 선호 태그 중 코스가 채운 비율)의 몫. 나머지는 선호와 맞는 매물 비율이다.
         * 0이면 매물 비율만 본다.
         */
        public Score withPreferenceCoverage(double share) {
            return new Score(discount, nightCoverage, dayCoverage, itemCount, budgetSlack, preference, travelPenalty,
                    diversityPenalty, maxDailyTravelMinutes, targetItemCount, urgency, urgencyDays, share);
        }
    }
}
