package com.tripit.eval;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.course.CandidateFilter;
import com.tripit.course.CourseProperties;
import com.tripit.course.SearchSpec;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.engine.CourseMetrics;
import com.tripit.course.engine.EngineInput;
import com.tripit.course.product.Product;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 무작위 조건으로 조합 엔진의 1등 코스와 "싼 매물부터 담기"를 비교한다.
 * 두 방법 모두 같은 후보와 같은 제약(예산, 시간, 거리)을 쓰고, 조건 완화와 외부 API는 쓰지 않는다.
 */
@Component
public class QualityEvaluator {

    /** 시연용 매물 SQL이 채우는 기간: 실행일 3일 뒤부터 20일 뒤까지. */
    private static final int FIRST_DAY = 3;
    private static final int LAST_DAY = 20;

    private final CandidateFilter candidateFilter;
    private final CombinationEngine engine;
    private final PreferenceTagRegistry preferenceTags;
    private final CourseProperties props;
    private final Clock clock;

    public QualityEvaluator(CandidateFilter candidateFilter, CombinationEngine engine, PreferenceTagRegistry preferenceTags,
                            CourseProperties props, Clock clock) {
        this.candidateFilter = candidateFilter;
        this.engine = engine;
        this.preferenceTags = preferenceTags;
        this.props = props;
        this.clock = clock;
    }

    public Report run(int count, long seed, List<String> regions) {
        List<Pair> pairs = new ArrayList<>();
        for (CourseConditions c : scenarios(count, seed, LocalDate.now(clock), regions)) {
            List<Product> candidates = candidateFilter.findCandidates(SearchSpec.from(c, null, c.startDate(), null), c.region());
            Set<Long> preferred = candidates.stream()
                    .filter(p -> c.preferences().stream().anyMatch(tag -> preferenceTags.matches(tag, p.searchableText())))
                    .map(Product::getId)
                    .collect(Collectors.toUnmodifiableSet());
            EngineInput input = new EngineInput(c.startDate(), c.endDate(), c.budget(), candidates,
                    !c.preferences().isEmpty(), preferred, props.maxNodes());
            pairs.add(new Pair(engine.search(input).courses().stream().findFirst().orElse(null), engine.greedyCheapest(input)));
        }
        return new Report(seed, pairs);
    }

    /** 같은 seed면 같은 조건이 나온다. */
    static List<CourseConditions> scenarios(int count, long seed, LocalDate today, List<String> regions) {
        Random random = new Random(seed);
        List<String> tags = List.of("바다", "맛집", "카페", "온천", "야경", "힐링");
        List<CourseConditions> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double r = random.nextDouble();
            int nights = r < 0.2 ? 0 : r < 0.7 ? 1 : 2;
            LocalDate start = today.plusDays(FIRST_DAY + random.nextInt(LAST_DAY - FIRST_DAY + 1 - nights));
            int people = 1 + random.nextInt(3);
            int budget = (10 + random.nextInt(51)) * 10_000; // 10만~60만 원
            List<String> preferences = random.nextDouble() < 0.3 ? List.of(tags.get(random.nextInt(tags.size()))) : List.of();
            String region = regions.get(random.nextInt(regions.size()));
            list.add(new CourseConditions(start, start.plusDays(nights), people, budget, region, List.of(), preferences, 0));
        }
        return list;
    }

    /** 만들지 못한 코스는 null. */
    record Pair(CourseCandidate engine, CourseCandidate cheapest) {

        boolean both() {
            return engine != null && cheapest != null;
        }
    }

    public record Report(long seed, List<Pair> pairs) {

        double average(boolean engine, ToDoubleFunction<CourseMetrics> value) {
            return pairs.stream().filter(Pair::both)
                    .mapToDouble(p -> value.applyAsDouble((engine ? p.engine() : p.cheapest()).metrics()))
                    .filter(v -> !Double.isNaN(v))
                    .average().orElse(0);
        }

        String toTable() {
            StringBuilder sb = new StringBuilder(String.format(
                    "== 추천 품질: 조건 %d개 (seed %d), 코스 생성 엔진 %d개 / 싼 순서 %d개. 아래 평균은 둘 다 만든 %d개 기준%n",
                    pairs.size(), seed, pairs.stream().filter(p -> p.engine() != null).count(),
                    pairs.stream().filter(p -> p.cheapest() != null).count(), pairs.stream().filter(Pair::both).count()));
            sb.append("항목 | 조합 엔진 | 싼 순서\n");
            row(sb, "할인액(원)", "%.0f", m -> m.totalOriginPrice() - m.totalPrice());
            row(sb, "할인율(%)", "%.1f", m -> 100.0 * (m.totalOriginPrice() - m.totalPrice()) / m.totalOriginPrice());
            row(sb, "결제 금액(원)", "%.0f", CourseMetrics::totalPrice);
            row(sb, "숙박으로 채운 밤(%)", "%.1f",
                    m -> m.tripNights() == 0 ? Double.NaN : 100.0 * m.coveredNights() / m.tripNights());
            row(sb, "일정이 있는 날(%)", "%.1f", m -> 100.0 * m.activityDays() / m.tripDays());
            row(sb, "매물 수", "%.2f", CourseMetrics::itemCount);
            row(sb, "하루 이동(분)", "%.1f", CourseMetrics::avgDailyTravelMinutes);
            return sb.toString();
        }

        private void row(StringBuilder sb, String name, String format, ToDoubleFunction<CourseMetrics> value) {
            sb.append(name).append(" | ").append(String.format(format, average(true, value)))
                    .append(" | ").append(String.format(format, average(false, value))).append('\n');
        }
    }
}
