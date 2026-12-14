package com.tripit.course.travel;

import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.engine.CourseSelector;
import com.tripit.course.plan.CoursePlan;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 이동시간 검증 (노션 4장). 조합 엔진은 직선거리 추정으로만 거른 상태라, 최종 후보 코스에만 경로 API를 불러 다시 확인한다.
 *
 * <ol>
 *   <li>다양성 선택으로 코스 N개를 고른다.</li>
 *   <li>각 코스의 이동 구간을 한꺼번에 병렬 조회한다 (캐시 → 카카오모빌리티 → 실패 시 직선거리 추정).</li>
 *   <li>체험 → 체험 구간에서 실제 이동시간이 두 체험 사이 간격보다 길면 그 코스를 빼고, 1로 돌아가 다시 고른다.</li>
 * </ol>
 * 검증 코스 수(max-verified-courses)와 전체 시간(deadline, 1초)을 넘기면 남은 코스는 추정치로 통과시킨다.
 */
@Slf4j
@Component
public class TravelTimeVerifier {

    private final TravelTimeService travelTimes;
    private final CourseSelector selector;
    private final CombinationEngine engine;
    private final VerifyProperties props;

    public TravelTimeVerifier(TravelTimeService travelTimes, CourseSelector selector, CombinationEngine engine,
                              VerifyProperties props) {
        this.travelTimes = travelTimes;
        this.selector = selector;
        this.engine = engine;
        this.props = props;
    }

    /**
     * @param ranked 점수 내림차순 코스 후보 (조합 엔진 결과)
     */
    public Verification select(List<CourseCandidate> ranked, int count) {
        long started = System.nanoTime();
        long deadlineNanos = started + props.deadline().toNanos();
        Set<String> rejected = new HashSet<>();
        Map<String, CourseTravel> verified = new HashMap<>();
        TravelTimeService.Stats stats = TravelTimeService.Stats.EMPTY;
        List<CourseSelector.Selected> selected = List.of();

        while (true) {
            List<CourseCandidate> pool = rejected.isEmpty() ? ranked
                    : ranked.stream().filter(c -> !rejected.contains(c.key())).toList();
            selected = selector.select(pool, count);
            List<CourseCandidate> toVerify = new ArrayList<>();
            for (CourseSelector.Selected s : selected) {
                if (!verified.containsKey(s.course().key())) {
                    toVerify.add(s.course());
                }
            }
            if (toVerify.isEmpty()) {
                break;
            }
            long remaining = deadlineNanos - System.nanoTime();
            boolean allowApi = remaining > 0 && verified.size() + toVerify.size() <= props.maxVerifiedCourses();

            Map<CourseCandidate, List<CoursePlan.Leg>> legsByCourse = new LinkedHashMap<>();
            List<TravelTimeService.LegKey> keys = new ArrayList<>();
            for (CourseCandidate course : toVerify) {
                List<CoursePlan.Leg> legs = CoursePlan.of(course, engine).legs();
                legsByCourse.put(course, legs);
                legs.forEach(leg -> keys.add(travelTimes.key(leg.from(), leg.to())));
            }
            TravelTimeService.Lookup lookup = travelTimes.lookup(keys, Duration.ofNanos(Math.max(0, remaining)), allowApi);
            stats = stats.plus(lookup.stats());

            boolean anyRejected = false;
            for (Map.Entry<CourseCandidate, List<CoursePlan.Leg>> entry : legsByCourse.entrySet()) {
                CourseTravel travel = evaluate(entry.getValue(), lookup);
                if (travel.infeasible()) {
                    rejected.add(entry.getKey().key());
                    anyRejected = true;
                } else {
                    verified.put(entry.getKey().key(), travel);
                }
            }
            if (!anyRejected) {
                break;
            }
        }
        if (!rejected.isEmpty()) {
            log.info("이동시간 검증에서 빠진 코스 {}개", rejected.size());
        }
        return new Verification(selected, verified, rejected.size(), stats);
    }

    private CourseTravel evaluate(List<CoursePlan.Leg> legs, TravelTimeService.Lookup lookup) {
        Map<Long, Integer> minutesFromPrev = new HashMap<>();
        boolean estimated = false;
        boolean failed = false;
        boolean infeasible = false;
        for (CoursePlan.Leg leg : legs) {
            TravelTimeService.LegTime time = lookup.times().get(travelTimes.key(leg.from(), leg.to()));
            minutesFromPrev.putIfAbsent(leg.to().getId(), time.minutes());
            estimated |= !time.source().real();
            failed |= time.source() == TravelTimeService.Source.FAILED;
            // 추정치로는 조합 엔진이 이미 걸렀으므로 실제 이동시간으로만 뺀다
            if (leg.timeConstrained() && time.source().real() && time.minutes() > leg.gapMinutes()) {
                infeasible = true;
            }
        }
        return new CourseTravel(Map.copyOf(minutesFromPrev), estimated, failed, infeasible);
    }

    /**
     * @param minutesFromPrev 상품 id → 직전 장소에서 오는 이동시간(분). 그날 첫 장소면 없음
     * @param estimated 직선거리 추정치가 하나라도 섞였는지 (응답의 travelEstimated)
     * @param failed 경로 API 호출이 실패한 구간이 있는지 (응답의 fallback)
     */
    public record CourseTravel(Map<Long, Integer> minutesFromPrev, boolean estimated, boolean failed,
                               boolean infeasible) {

        public static CourseTravel unverified() {
            return new CourseTravel(Map.of(), true, false, false);
        }
    }

    /**
     * @param travelByKey 코스 key → 검증 결과
     * @param rejectedCount 실제 이동시간이 맞지 않아 뺀 코스 수
     */
    public record Verification(List<CourseSelector.Selected> selected, Map<String, CourseTravel> travelByKey,
                               int rejectedCount, TravelTimeService.Stats stats) {

        public CourseTravel travelOf(CourseCandidate course) {
            return travelByKey.getOrDefault(course.key(), CourseTravel.unverified());
        }
    }
}
