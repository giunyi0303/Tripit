package com.tripit.course.plan;

import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.product.Product;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 코스를 날짜별 동선으로 펼친 것. 이동시간 검증과 빈 일정 채우기가 같이 쓴다.
 *
 * <p>d일차 동선 = 전날 밤 숙소 → 그날 체험·입장권(시간순) → 그날 밤 숙소. 조합 엔진의 거리 계산과 같은 모델이다.
 */
public final class CoursePlan {

    private final LocalDate startDate;
    private final List<Day> days;
    private final CombinationEngine engine;

    private CoursePlan(LocalDate startDate, List<Day> days, CombinationEngine engine) {
        this.startDate = startDate;
        this.days = days;
        this.engine = engine;
    }

    public static CoursePlan of(CourseCandidate course, CombinationEngine engine) {
        int nights = (int) ChronoUnit.DAYS.between(course.startDate(), course.endDate());
        Product[] stayByNight = new Product[Math.max(nights, 0)];
        List<List<Product>> activitiesByDay = new ArrayList<>();
        for (int d = 0; d <= nights; d++) {
            activitiesByDay.add(new ArrayList<>());
        }
        for (Product p : course.products()) {
            LocalDateTime start = engine.effectiveStart(p);
            if (p.getType().isStay()) {
                int first = (int) ChronoUnit.DAYS.between(course.startDate(), start.toLocalDate());
                int count = (int) ChronoUnit.DAYS.between(start.toLocalDate(), engine.effectiveEnd(p).toLocalDate());
                for (int k = 0; k < count; k++) {
                    int night = first + k;
                    if (night >= 0 && night < nights) {
                        stayByNight[night] = p;
                    }
                }
            } else {
                int day = (int) ChronoUnit.DAYS.between(course.startDate(), start.toLocalDate());
                if (day >= 0 && day <= nights) {
                    activitiesByDay.get(day).add(p);
                }
            }
        }
        List<Day> days = new ArrayList<>();
        for (int d = 0; d <= nights; d++) {
            List<Product> activities = activitiesByDay.get(d);
            activities.sort(Comparator.comparing(engine::effectiveStart));
            Product morning = d > 0 ? stayByNight[d - 1] : null;
            Product evening = d < nights ? stayByNight[d] : null;
            days.add(new Day(d, course.startDate().plusDays(d), morning, List.copyOf(activities), evening));
        }
        return new CoursePlan(course.startDate(), List.copyOf(days), engine);
    }

    public LocalDate startDate() {
        return startDate;
    }

    public List<Day> days() {
        return days;
    }

    public LocalDateTime start(Product p) {
        return engine.effectiveStart(p);
    }

    public LocalDateTime end(Product p) {
        return engine.effectiveEnd(p);
    }

    /**
     * 모든 이동 구간. 같은 숙소에 연박하면서 그날 체험이 없으면 이동이 없으므로 빠진다.
     */
    public List<Leg> legs() {
        List<Leg> legs = new ArrayList<>();
        for (Day day : days) {
            Product prev = day.morningStay();
            for (Product activity : day.activities()) {
                if (prev != null) {
                    legs.add(leg(day, prev, activity));
                }
                prev = activity;
            }
            if (day.eveningStay() != null && prev != null && prev != day.eveningStay()) {
                legs.add(leg(day, prev, day.eveningStay()));
            }
        }
        return legs;
    }

    private Leg leg(Day day, Product from, Product to) {
        boolean constrained = !from.getType().isStay() && !to.getType().isStay();
        long gap = constrained ? ChronoUnit.MINUTES.between(end(from), start(to)) : Long.MAX_VALUE;
        return new Leg(day.index(), from, to, constrained, gap);
    }

    /**
     * @param index 0부터 시작하는 여행 일차
     * @param morningStay 전날 밤 숙소 (첫날이거나 전날 숙박이 없으면 null)
     * @param eveningStay 그날 밤 숙소 (마지막 날이거나 숙박이 없으면 null)
     */
    public record Day(int index, LocalDate date, Product morningStay, List<Product> activities, Product eveningStay) {

        public boolean isEmpty() {
            return morningStay == null && activities.isEmpty() && eveningStay == null;
        }
    }

    /**
     * 이동 구간 하나.
     *
     * @param timeConstrained 체험 → 체험 구간이면 true. 앞 체험이 끝나고 뒤 체험이 시작하기 전에 도착해야 한다.
     *                        숙소가 낀 구간은 체크인·체크아웃 시각 안에서 드나드는 시간을 조절할 수 있어 제약이 없다.
     * @param gapMinutes 체험 → 체험 구간의 여유 시간 (제약 없는 구간은 Long.MAX_VALUE)
     */
    public record Leg(int dayIndex, Product from, Product to, boolean timeConstrained, long gapMinutes) {
    }
}
