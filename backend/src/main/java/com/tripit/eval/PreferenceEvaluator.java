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
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 선호 점수의 취향 충족률 몫 비교. 선호 태그를 1개 또는 2개 고른 무작위 조건(날짜는 정하지 않음)으로 몫마다 상위 3개 코스를 뽑아,
 * 요청한 태그를 모두 채운 코스가 1위에 오는지, 대신 금액과 이동시간이 얼마나 바뀌는지 본다.
 * 실제 추천과 같은 후보·여행·엔진·다양성 선택을 쓰고, 이동시간 API와 LLM은 부르지 않는다.
 */
@Component
public class PreferenceEvaluator {

    /** 0은 선호와 맞는 매물 비율만 (전 방식) */
    static final double[] SHARES = {0, 0.5, 0.7, 1};
    private static final int COURSE_COUNT = 3;

    private final CandidateFilter candidateFilter;
    private final PreferenceTagRegistry preferenceTags;
    private final CourseProperties props;
    private final Clock clock;

    public PreferenceEvaluator(CandidateFilter candidateFilter, PreferenceTagRegistry preferenceTags, CourseProperties props,
                               Clock clock) {
        this.candidateFilter = candidateFilter;
        this.preferenceTags = preferenceTags;
        this.props = props;
        this.clock = clock;
    }

    record Scenario(CourseConditions conditions, int nights) {
    }

    /** 같은 seed면 같은 조건. 절반은 선호 1개, 절반은 서로 다른 선호 2개. */
    List<Scenario> scenarios(int count, long seed, List<String> regions) {
        Random random = new Random(seed);
        List<String> tags = List.copyOf(preferenceTags.allTags());
        List<Scenario> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double r = random.nextDouble();
            int nights = r < 0.2 ? 0 : r < 0.7 ? 1 : 2;
            int people = 1 + random.nextInt(3);
            int budget = (15 + random.nextInt(46)) * 10_000;
            String first = tags.get(random.nextInt(tags.size()));
            List<String> preferences = List.of(first);
            if (i % 2 == 1) {
                String second;
                do {
                    second = tags.get(random.nextInt(tags.size()));
                } while (second.equals(first));
                preferences = List.of(first, second);
            }
            String region = regions.get(random.nextInt(regions.size()));
            list.add(new Scenario(new CourseConditions(null, null, people, budget, region, List.of(), preferences, 0), nights));
        }
        return list;
    }

    public Report run(int count, long seed, List<String> regions) {
        LocalDate today = LocalDate.now(clock);
        List<Scenario> scenarios = scenarios(count, seed, regions);
        List<List<Product>> candidates = scenarios.stream()
                .map(s -> candidateFilter.findCandidates(SearchSpec.from(s.conditions(), s.nights(), today, null),
                        s.conditions().region()))
                .toList();
        CourseSelector selector = new CourseSelector(props.score().diversityPenalty());
        List<List<List<CourseCandidate>>> picked = new ArrayList<>(); // [share][scenario] -> 상위 3개
        boolean[] feasible = new boolean[scenarios.size()];
        for (double share : SHARES) {
            CourseProperties.Score score = props.score().withPreferenceCoverage(share);
            CombinationEngine engine = new CombinationEngine(props, new CourseScorer(score));
            List<List<CourseCandidate>> perScenario = new ArrayList<>();
            for (int i = 0; i < scenarios.size(); i++) {
                List<CourseCandidate> pool = search(engine, scenarios.get(i), candidates.get(i), today);
                if (pool.stream().anyMatch(c -> covered(c.metrics()))) {
                    feasible[i] = true;
                }
                perScenario.add(selector.select(pool, COURSE_COUNT).stream().map(CourseSelector.Selected::course).toList());
            }
            picked.add(perScenario);
        }
        List<Row> rows = new ArrayList<>();
        for (int tagCount = 1; tagCount <= 2; tagCount++) {
            for (int s = 0; s < SHARES.length; s++) {
                rows.add(row(SHARES[s], tagCount, scenarios, picked.get(s), feasible));
            }
        }
        return new Report(seed, scenarios.size(), rows);
    }

    private static Row row(double share, int tagCount, List<Scenario> scenarios, List<List<CourseCandidate>> picked,
                           boolean[] feasible) {
        int cases = 0;
        int firstCovers = 0;
        int anyCovers = 0;
        int firstCount = 0;
        double price = 0;
        double travel = 0;
        double ratio = 0;
        for (int i = 0; i < scenarios.size(); i++) {
            if (scenarios.get(i).conditions().preferences().size() != tagCount || !feasible[i] || picked.get(i).isEmpty()) {
                continue;
            }
            cases++;
            CourseMetrics first = picked.get(i).get(0).metrics();
            if (covered(first)) {
                firstCovers++;
            }
            if (picked.get(i).stream().anyMatch(c -> covered(c.metrics()))) {
                anyCovers++;
            }
            firstCount++;
            price += first.totalPrice();
            travel += first.avgDailyTravelMinutes();
            ratio += first.preferenceRatio() == null ? 0 : first.preferenceRatio();
        }
        int n = Math.max(firstCount, 1);
        return new Row(share, tagCount, cases, cases == 0 ? 0 : (double) firstCovers / cases, anyCovers, price / n,
                travel / n, ratio / n);
    }

    private static boolean covered(CourseMetrics m) {
        return m.preferenceCoverage() != null && m.preferenceCoverage() >= 1;
    }

    private List<CourseCandidate> search(CombinationEngine engine, Scenario s, List<Product> candidates, LocalDate today) {
        List<LocalDate> starts = candidates.stream().map(p -> p.getStartAt().toLocalDate()).distinct().sorted().toList();
        int nodesPerRun = starts.isEmpty() ? 0 : Math.max(1_000, props.maxNodes() / starts.size());
        List<String> preferences = s.conditions().preferences();
        List<CourseCandidate> all = new ArrayList<>();
        for (LocalDate start : starts) {
            LocalDate end = start.plusDays(s.nights());
            List<Product> trip = candidates.stream()
                    .filter(p -> !p.getStartAt().isBefore(start.atStartOfDay()) && !p.getEndAt().isAfter(end.plusDays(1).atStartOfDay()))
                    .limit(props.candidateLimit()).toList();
            Set<Long> preferred = trip.stream()
                    .filter(p -> preferences.stream().anyMatch(tag -> p.matches(tag, preferenceTags)))
                    .map(Product::getId).collect(Collectors.toUnmodifiableSet());
            List<Set<Long>> groups = preferences.stream()
                    .map(tag -> trip.stream().filter(p -> p.matches(tag, preferenceTags)).map(Product::getId)
                            .collect(Collectors.toUnmodifiableSet()))
                    .toList();
            all.addAll(engine.search(new EngineInput(start, end, s.conditions().budget(), trip, true, preferred, nodesPerRun,
                    today, List.of(), false, groups)).courses());
        }
        all.sort(Comparator.comparingDouble(CourseCandidate::score).reversed());
        return all;
    }

    /**
     * @param cases 요청한 태그를 모두 채우는 코스가 어느 몫에서든 하나라도 나온 조건 수
     * @param firstCovers 그중 1위 코스가 태그를 모두 채운 비율
     * @param anyCovers 상위 3개 중 하나라도 모두 채운 조건 수
     * @param ratio 1위 코스에서 선호와 맞는 매물 비율 평균
     */
    record Row(double share, int tagCount, int cases, double firstCovers, int anyCovers, double price, double travel,
               double ratio) {
    }

    public record Report(long seed, int scenarios, List<Row> rows) {

        String toTable() {
            StringBuilder sb = new StringBuilder(String.format(
                    "== 취향 충족률: 날짜를 정하지 않은 조건 %d개 (seed %d, 절반은 선호 1개, 절반은 2개)%n", scenarios, seed));
            sb.append("선호 수 | 충족률 몫 | 비교 조건 | 1위가 모두 충족(%) | 상위 3개 중 충족 | 1위 금액(원) | 1위 하루 이동(분) | 1위 선호 매물 비율(%)\n");
            for (Row r : rows) {
                sb.append(String.format("%d | %.1f | %d | %.1f | %d | %,.0f | %.1f | %.1f%n", r.tagCount(), r.share(), r.cases(),
                        100 * r.firstCovers(), r.anyCovers(), r.price(), r.travel(), 100 * r.ratio()));
            }
            return sb.toString();
        }
    }
}
