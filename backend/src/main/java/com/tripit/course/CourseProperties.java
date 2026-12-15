package com.tripit.course;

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
                        double maxDailyTravelMinutes, int targetItemCount, double urgency, int urgencyDays) {

        public Score {
            targetItemCount = targetItemCount <= 0 ? 3 : targetItemCount;
            urgencyDays = urgencyDays <= 0 ? 7 : urgencyDays;
        }

        public static Score defaults() {
            return new Score(0.30, 0.20, 0.20, 0.15, 0.05, 0.10, 0.20, 0.30, 180, 3, 0, 7);
        }

        public Score withUrgency(double weight) {
            return new Score(discount, nightCoverage, dayCoverage, itemCount, budgetSlack, preference, travelPenalty,
                    diversityPenalty, maxDailyTravelMinutes, targetItemCount, weight, urgencyDays);
        }
    }
}
