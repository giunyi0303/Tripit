package com.tripit.eval;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.course.CandidateFilter;
import com.tripit.course.CourseProperties;
import com.tripit.course.SearchSpec;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.engine.CourseMetrics;
import com.tripit.course.engine.CourseScorer;
import com.tripit.course.engine.CourseSelector;
import com.tripit.course.engine.EngineInput;
import com.tripit.course.product.Product;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 여행 스타일별 가중치의 효과. 같은 무작위 조건(날짜를 정하지 않음)에 스타일만 바꿔 상위 3개 코스를 뽑고,
 * 할인율, 예산 사용, 숙박·낮 일정 충족, 매물 수, 이동시간이 스타일이 바라는 쪽으로 움직였는지 본다.
 * 실제 추천과 같은 후보·여행·엔진·다양성 선택을 쓰고, 이동시간 API와 LLM은 부르지 않는다.
 */
@Component
public class StyleEvaluator {

    /** null은 스타일을 말하지 않은 보통 */
    static final List<String> STYLES = Arrays.asList(null, CourseConditions.VALUE, CourseConditions.REST, CourseConditions.ACTIVE);
    private static final int COURSE_COUNT = 3;

    private final CandidateFilter candidateFilter;
    private final PreferenceTagRegistry preferenceTags;
    private final CourseProperties props;
    private final Clock clock;

    public StyleEvaluator(CandidateFilter candidateFilter, PreferenceTagRegistry preferenceTags, CourseProperties props,
                          Clock clock) {
        this.candidateFilter = candidateFilter;
        this.preferenceTags = preferenceTags;
        this.props = props;
        this.clock = clock;
    }

    public Report run(int count, long seed, List<String> regions) {
        LocalDate today = LocalDate.now(clock);
        List<UrgencyEvaluator.Scenario> scenarios = UrgencyEvaluator.scenarios(count, seed, regions);
        List<List<Product>> candidates = scenarios.stream()
                .map(s -> candidateFilter.findCandidates(SearchSpec.from(s.conditions(), s.nights(), today, null),
                        s.conditions().region()))
                .toList();
        CourseSelector selector = new CourseSelector(props.score().diversityPenalty());
        List<Row> rows = new ArrayList<>();
        for (String style : STYLES) {
            CourseProperties tuned = props.forStyle(style);
            CombinationEngine engine = new CombinationEngine(tuned, new CourseScorer(tuned.score()));
            Totals t = new Totals();
            for (int i = 0; i < scenarios.size(); i++) {
                UrgencyEvaluator.Scenario s = scenarios.get(i);
                for (CourseSelector.Selected selected : selector.select(search(engine, s, candidates.get(i), today), COURSE_COUNT)) {
                    t.add(selected.course().metrics());
                }
            }
            rows.add(t.row(style == null ? "보통" : style));
        }
        return new Report(seed, scenarios.size(), rows);
    }

    /** 실제 추천의 "언제든" 탐색처럼 매물이 시작하는 날마다 출발해 보고 모든 여행의 코스를 점수순으로 모은다. */
    private List<CourseCandidate> search(CombinationEngine engine, UrgencyEvaluator.Scenario s, List<Product> candidates,
                                         LocalDate today) {
        List<LocalDate> starts = candidates.stream().map(p -> p.getStartAt().toLocalDate()).distinct().sorted().toList();
        int nodesPerRun = starts.isEmpty() ? 0 : Math.max(1_000, props.maxNodes() / starts.size());
        Set<Long> preferred = candidates.stream()
                .filter(p -> s.conditions().preferences().stream().anyMatch(tag -> p.matches(tag, preferenceTags)))
                .map(Product::getId).collect(Collectors.toUnmodifiableSet());
        List<CourseCandidate> all = new ArrayList<>();
        for (LocalDate start : starts) {
            LocalDate end = start.plusDays(s.nights());
            List<Product> trip = candidates.stream()
                    .filter(p -> !p.getStartAt().isBefore(start.atStartOfDay()) && !p.getEndAt().isAfter(end.plusDays(1).atStartOfDay()))
                    .limit(props.candidateLimit()).toList();
            all.addAll(engine.search(new EngineInput(start, end, s.conditions().budget(), trip,
                    !s.conditions().preferences().isEmpty(), preferred, nodesPerRun, today)).courses());
        }
        all.sort(Comparator.comparingDouble(CourseCandidate::score).reversed());
        return all;
    }

    private static final class Totals {
        int courses;
        double discount;
        double budgetUsed;
        int nights;
        int coveredNights;
        int days;
        int activityDays;
        int items;
        double travel;
        int withPreferences;
        double preference;

        void add(CourseMetrics m) {
            courses++;
            discount += 1 - (double) m.totalPrice() / m.totalOriginPrice();
            budgetUsed += (double) m.totalPrice() / m.budget();
            nights += m.tripNights();
            coveredNights += m.coveredNights();
            days += m.tripDays();
            activityDays += m.activityDays();
            items += m.itemCount();
            travel += m.avgDailyTravelMinutes();
            if (m.preferenceRatio() != null) {
                withPreferences++;
                preference += m.preferenceRatio();
            }
        }

        Row row(String style) {
            int n = Math.max(courses, 1);
            return new Row(style, courses, discount / n, budgetUsed / n, nights == 0 ? 0 : (double) coveredNights / nights,
                    days == 0 ? 0 : (double) activityDays / days, (double) items / n, travel / n,
                    withPreferences == 0 ? 0 : preference / withPreferences);
        }
    }

    /**
     * @param budgetUsed 코스 금액 ÷ 예산 평균
     * @param nightCoverage 숙박으로 채운 밤 ÷ 전체 밤
     * @param dayCoverage 체험·입장권이 있는 날 ÷ 전체 날
     * @param travelMinutes 하루 평균 이동시간(분, 직선거리 추정)
     * @param preference 선호가 있는 조건에서 선호와 맞는 매물 비율
     */
    record Row(String style, int courses, double discount, double budgetUsed, double nightCoverage, double dayCoverage,
               double items, double travelMinutes, double preference) {
    }

    public record Report(long seed, int scenarios, List<Row> rows) {

        String toTable() {
            StringBuilder sb = new StringBuilder(String.format(
                    "== 여행 스타일별 가중치: 날짜를 정하지 않은 조건 %d개 (seed %d), 스타일마다 상위 %d개 코스%n",
                    scenarios, seed, COURSE_COUNT));
            sb.append("스타일 | 코스 수 | 할인율(%) | 예산 사용(%) | 숙박 충족(%) | 낮 일정 충족(%) | 매물 수 | 하루 이동(분) | 선호 일치(%)\n");
            for (Row r : rows) {
                sb.append(String.format("%s | %d | %.1f | %.1f | %.1f | %.1f | %.2f | %.1f | %.1f%n", r.style(), r.courses(),
                        100 * r.discount(), 100 * r.budgetUsed(), 100 * r.nightCoverage(), 100 * r.dayCoverage(), r.items(),
                        r.travelMinutes(), 100 * r.preference()));
            }
            return sb.toString();
        }
    }
}
