package com.tripit.eval;

import com.tripit.course.CandidateFilter;
import com.tripit.course.CourseProperties;
import com.tripit.course.SearchSpec;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.engine.CourseMetrics;
import com.tripit.course.engine.CoursePurpose;
import com.tripit.course.engine.CourseScorer;
import com.tripit.course.engine.CourseSelector;
import com.tripit.course.product.Product;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 목적별 3코스 비교. 같은 후보에서 점수순으로 3개를 고를 때(전 방식)와 목적을 붙여 고를 때, 3개 안에서 가장 싼 코스·이동이 가장
 * 짧은 코스·취향을 가장 많이 채운 코스 등이 얼마나 나아지고, 대신 점수가 얼마나 내려가는지 본다.
 * 조건은 선호 점수 비교와 같은 무작위 조건(선호 1~2개)이고, 엔진은 기본 가중치 하나로 돌린다. LLM과 이동시간 API는 부르지 않는다.
 */
@Component
public class PurposeEvaluator {

    private static final int COURSE_COUNT = 3;
    private static final List<String> STYLES = java.util.Arrays.asList(null, "VALUE", "REST", "ACTIVE");

    private final PreferenceEvaluator preferenceEvaluator;
    private final CandidateFilter candidateFilter;
    private final CourseProperties props;
    private final Clock clock;

    public PurposeEvaluator(PreferenceEvaluator preferenceEvaluator, CandidateFilter candidateFilter, CourseProperties props,
                            Clock clock) {
        this.preferenceEvaluator = preferenceEvaluator;
        this.candidateFilter = candidateFilter;
        this.props = props;
        this.clock = clock;
    }

    public String run(int count, long seed, List<String> regions) {
        LocalDate today = LocalDate.now(clock);
        CombinationEngine engine = new CombinationEngine(props, new CourseScorer(props.score()));
        CourseSelector selector = new CourseSelector(props.score().diversityPenalty());
        List<List<CourseCandidate>> pools = new ArrayList<>();
        for (PreferenceEvaluator.Scenario s : preferenceEvaluator.scenarios(count, seed, regions)) {
            List<Product> candidates = candidateFilter.findCandidates(SearchSpec.from(s.conditions(), s.nights(), today, null),
                    s.conditions().region());
            List<CourseCandidate> pool = preferenceEvaluator.search(engine, s, candidates, today);
            if (selector.select(pool, COURSE_COUNT).size() == COURSE_COUNT) {
                pools.add(pool);
            }
        }
        StringBuilder sb = new StringBuilder(String.format(
                "== 목적별 3코스: 무작위 조건 %d개 중 코스 3개가 나온 %d개, 3개 안에서 가장 좋은 값의 평균%n", count, pools.size()));
        sb.append("| 고르는 방식 | 가장 싼 코스 | 가장 짧은 하루 이동 | 가장 높은 취향 충족 | 가장 적은 하루 매물 수 | 가장 많은 체험일 비율 | 3개 평균 점수 | 첫 코스 점수 |\n");
        sb.append("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");
        sb.append(row("점수순 (전 방식)", pools, pool -> selector.select(pool, COURSE_COUNT)));
        for (String style : STYLES) {
            List<CoursePurpose> purposes = CoursePurpose.forRequest(style, true);
            String name = (style == null ? "스타일 없음" : style) + ": "
                    + purposes.stream().map(CoursePurpose::label).collect(Collectors.joining(", "));
            sb.append(row(name, pools, pool -> selector.select(pool, COURSE_COUNT, purposes)));
        }
        return sb.toString();
    }

    private static String row(String name, List<List<CourseCandidate>> pools,
                              java.util.function.Function<List<CourseCandidate>, List<CourseSelector.Selected>> pick) {
        double price = 0, travel = 0, coverage = 0, perDay = 0, activity = 0, score = 0, first = 0;
        for (List<CourseCandidate> pool : pools) {
            List<CourseCandidate> chosen = pick.apply(pool).stream().map(CourseSelector.Selected::course).toList();
            price += min(chosen, m -> m.totalPrice());
            travel += min(chosen, CourseMetrics::avgDailyTravelMinutes);
            coverage += -min(chosen, m -> -(m.preferenceCoverage() == null ? 0 : m.preferenceCoverage()));
            perDay += min(chosen, m -> (double) m.itemCount() / m.tripDays());
            activity += -min(chosen, m -> -(double) m.activityDays() / m.tripDays());
            score += chosen.stream().mapToDouble(CourseCandidate::score).average().orElse(0);
            first += chosen.get(0).score();
        }
        int n = Math.max(1, pools.size());
        return String.format("| %s | %,.0f원 | %.1f분 | %.1f%% | %.2f개 | %.1f%% | %.3f | %.3f |%n", name, price / n, travel / n,
                100 * coverage / n, perDay / n, 100 * activity / n, score / n, first / n);
    }

    private static double min(List<CourseCandidate> chosen, ToDoubleFunction<CourseMetrics> f) {
        return chosen.stream().mapToDouble(c -> f.applyAsDouble(c.metrics())).min().orElse(0);
    }
}
