package com.tripit.course.engine;

import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * 추천 코스 3개에 하나씩 붙이는 목적. 같은 후보 안에서 목적마다 그 목적에 가장 맞는 코스를 고른다.
 * 여행 스타일과 선호를 말했는지에 따라 어떤 목적 3개를 보여 줄지 정한다({@link #forRequest}).
 */
public enum CoursePurpose {
    /** 점수가 가장 높은 코스 */
    BEST("종합 추천", m -> 0),
    /** 결제 금액이 적고 할인을 많이 받는 코스 */
    VALUE("가성비 코스", m -> discount(m) * 0.5 - m.totalPrice() / 1_000_000.0),
    /** 고른 선호를 많이 채운 코스 */
    TASTE("취향 맞춤 코스", m -> m.preferenceCoverage() != null ? m.preferenceCoverage()
            : m.preferenceRatio() != null ? m.preferenceRatio() : 0),
    /** 하루 이동이 짧은 코스 */
    CLOSE("이동 최소 코스", m -> -m.avgDailyTravelMinutes()),
    /** 하루에 하는 일이 적어 쉬는 시간이 많은 코스 */
    RELAXED("여유로운 코스", m -> -(double) m.itemCount() / m.tripDays()),
    /** 체험·입장권이 많은 코스 */
    FULL("알찬 코스", m -> (double) m.activityDays() / m.tripDays() + m.itemCount() * 0.1),
    /** 사용일이 가까워 싸게 나온 매물이 많은 코스 */
    URGENT("마감 임박 특가", m -> (m.urgencyRatio() == null ? 0 : m.urgencyRatio()) * 0.6 + discount(m) * 0.4);

    private final String label;
    private final ToDoubleFunction<CourseMetrics> key;

    CoursePurpose(String label, ToDoubleFunction<CourseMetrics> key) {
        this.label = label;
        this.key = key;
    }

    public String label() {
        return label;
    }

    /** 이 목적에 맞는 정도. 클수록 맞는다. 코스끼리 비교할 때만 쓴다 */
    double key(CourseMetrics metrics) {
        return key.applyAsDouble(metrics);
    }

    private static double discount(CourseMetrics m) {
        return m.totalOriginPrice() <= 0 ? 0 : (double) (m.totalOriginPrice() - m.totalPrice()) / m.totalOriginPrice();
    }

    /**
     * 보여 줄 목적 3개. 선호를 말했으면 "종합 추천" 자리에 "취향 맞춤"을 쓴다.
     * 휴양은 쉬는 코스와 짧은 이동, 액티비티는 알찬 코스, 가성비는 싼 코스와 마감 임박 특가를 앞에 둔다.
     */
    public static List<CoursePurpose> forRequest(String travelStyle, boolean hasPreferences) {
        CoursePurpose main = hasPreferences ? TASTE : BEST;
        if (travelStyle == null) {
            return List.of(main, VALUE, CLOSE);
        }
        return switch (travelStyle) {
            case "VALUE" -> List.of(VALUE, URGENT, main);
            case "REST" -> List.of(main, RELAXED, CLOSE);
            case "ACTIVE" -> List.of(FULL, main, VALUE);
            default -> List.of(main, VALUE, CLOSE);
        };
    }
}
