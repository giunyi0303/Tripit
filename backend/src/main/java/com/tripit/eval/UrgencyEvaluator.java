package com.tripit.eval;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.course.CandidateFilter;
import com.tripit.course.CourseProperties;
import com.tripit.course.SearchSpec;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.engine.CourseScorer;
import com.tripit.course.engine.CourseSelector;
import com.tripit.course.engine.EngineInput;
import com.tripit.course.product.Product;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 사용일 임박 가산점의 효과. 날짜를 정하지 않은("언제든") 무작위 조건으로 가중치마다 상위 3개 코스를 뽑아,
 * 판매자 쪽(임박 매물이 추천에 들어간 비율)과 구매자 쪽(할인율, 가산점을 뺀 점수)을 비교한다.
 * 실제 추천과 같은 후보·여행·엔진·다양성 선택을 쓰고, 이동시간 API와 LLM은 부르지 않는다.
 */
@Component
public class UrgencyEvaluator {

    /** 비교할 가중치. 0은 가산점 없음 */
    static final double[] WEIGHTS = {0, 0.05, 0.1, 0.2, 0.3};
    /** 판매자 쪽 지표에서 "임박"으로 보는 기준: 사용일까지 이 날짜 이하 */
    static final int URGENT_DAYS = 3;
    private static final int COURSE_COUNT = 3;

    private final CandidateFilter candidateFilter;
    private final PreferenceTagRegistry preferenceTags;
    private final CourseProperties props;
    private final Clock clock;

    public UrgencyEvaluator(CandidateFilter candidateFilter, PreferenceTagRegistry preferenceTags, CourseProperties props,
                            Clock clock) {
        this.candidateFilter = candidateFilter;
        this.preferenceTags = preferenceTags;
        this.props = props;
        this.clock = clock;
    }

    public Report run(int count, long seed, List<String> regions) {
        LocalDate today = LocalDate.now(clock);
        List<Scenario> scenarios = scenarios(count, seed, regions);
        CourseScorer buyerScorer = new CourseScorer(props.score().withUrgency(0));
        CourseSelector selector = new CourseSelector(props.score().diversityPenalty());
        Set<Long> urgentCandidates = new HashSet<>();
        List<Row> rows = new ArrayList<>();
        for (double weight : WEIGHTS) {
            CombinationEngine engine = new CombinationEngine(props, new CourseScorer(props.score().withUrgency(weight)));
            int courses = 0;
            int items = 0;
            int urgentItems = 0;
            double discount = 0;
            double buyerScore = 0;
            Set<Long> urgentShown = new HashSet<>();
            for (Scenario s : scenarios) {
                List<Product> candidates = candidateFilter.findCandidates(
                        SearchSpec.from(s.conditions(), s.nights(), today, null), s.conditions().region());
                candidates.stream().filter(p -> daysLeft(today, p) <= URGENT_DAYS).map(Product::getId).forEach(urgentCandidates::add);
                for (CourseSelector.Selected selected : selector.select(search(engine, s, candidates, today), COURSE_COUNT)) {
                    CourseCandidate course = selected.course();
                    courses++;
                    discount += 1 - (double) course.metrics().totalPrice() / course.metrics().totalOriginPrice();
                    buyerScore += buyerScorer.score(course.metrics());
                    for (Product p : course.products()) {
                        items++;
                        if (daysLeft(today, p) <= URGENT_DAYS) {
                            urgentItems++;
                            urgentShown.add(p.getId());
                        }
                    }
                }
            }
            rows.add(new Row(weight, courses, items == 0 ? 0 : (double) urgentItems / items, urgentShown.size(),
                    courses == 0 ? 0 : discount / courses, courses == 0 ? 0 : buyerScore / courses));
        }
        return new Report(seed, scenarios.size(), urgentCandidates.size(), rows);
    }

    /** 실제 추천의 "언제든" 탐색처럼 매물이 시작하는 날마다 출발해 보고 모든 여행의 코스를 점수순으로 모은다. */
    private List<CourseCandidate> search(CombinationEngine engine, Scenario s, List<Product> candidates, LocalDate today) {
        List<LocalDate> starts = candidates.stream().map(p -> p.getStartAt().toLocalDate()).distinct().sorted().toList();
        int nodesPerRun = starts.isEmpty() ? 0 : Math.max(1_000, props.maxNodes() / starts.size());
        Set<Long> preferred = candidates.stream()
                .filter(p -> s.conditions().preferences().stream().anyMatch(tag -> preferenceTags.matches(tag, p.searchableText())))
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

    private static long daysLeft(LocalDate today, Product p) {
        return ChronoUnit.DAYS.between(today, p.getStartAt().toLocalDate());
    }

    record Scenario(CourseConditions conditions, int nights) {
    }

    /** 같은 seed면 같은 조건이 나온다. 날짜는 정하지 않는다. */
    static List<Scenario> scenarios(int count, long seed, List<String> regions) {
        Random random = new Random(seed);
        List<String> tags = List.of("바다", "맛집", "카페", "온천", "야경", "힐링");
        List<Scenario> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double r = random.nextDouble();
            int nights = r < 0.2 ? 0 : r < 0.7 ? 1 : 2;
            int people = 1 + random.nextInt(3);
            int budget = (10 + random.nextInt(51)) * 10_000;
            List<String> preferences = random.nextDouble() < 0.3 ? List.of(tags.get(random.nextInt(tags.size()))) : List.of();
            String region = regions.get(random.nextInt(regions.size()));
            list.add(new Scenario(new CourseConditions(null, null, people, budget, region, List.of(), preferences, 0), nights));
        }
        return list;
    }

    /**
     * @param urgentShare 추천된 매물 중 사용일이 URGENT_DAYS일 안에 있는 매물 비율
     * @param urgentShown 한 번이라도 추천 3개에 들어간 임박 매물 수
     * @param buyerScore 가산점을 뺀 코스 점수 평균 (구매자 쪽 품질)
     */
    record Row(double weight, int courses, double urgentShare, int urgentShown, double discount, double buyerScore) {
    }

    public record Report(long seed, int scenarios, int urgentCandidates, List<Row> rows) {

        String toTable() {
            StringBuilder sb = new StringBuilder(String.format(
                    "== 사용일 임박 가산점: 날짜를 정하지 않은 조건 %d개 (seed %d), 후보에 나온 임박 매물(%d일 안) %d개%n",
                    scenarios, seed, URGENT_DAYS, urgentCandidates));
            sb.append("가중치 | 코스 수 | 추천 매물 중 임박 비율(%) | 추천된 임박 매물 | 할인율(%) | 구매자 점수(가산점 제외)\n");
            for (Row row : rows) {
                sb.append(String.format("%.2f | %d | %.1f | %d (%.0f%%) | %.1f | %.4f%n", row.weight(), row.courses(),
                        100 * row.urgentShare(), row.urgentShown(),
                        urgentCandidates == 0 ? 0 : 100.0 * row.urgentShown() / urgentCandidates,
                        100 * row.discount(), row.buyerScore()));
            }
            return sb.toString();
        }
    }
}
