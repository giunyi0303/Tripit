package com.tripit.course;

import static com.tripit.support.TestFixtures.stay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tripit.ai.parse.ConditionValidator;
import com.tripit.course.dto.RecommendRequest;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseScorer;
import com.tripit.course.engine.CourseSelector;
import com.tripit.course.product.Product;
import com.tripit.course.tradeoff.TradeOff;
import com.tripit.course.tradeoff.TradeOffAdvisor;
import com.tripit.course.tradeoff.TradeOffResponse;
import com.tripit.support.TestFixtures;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 코스가 적게 나오는 조건에서 하나씩 바꿔 보는 대안 제안. LLM과 외부 API는 부르지 않는다. */
class TradeOffAdvisorTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);
    private static final LocalDate DAY2 = DAY1.plusDays(1);
    private static final LocalDate DAY3 = DAY1.plusDays(2);

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-11T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    private final CourseProperties props = CourseProperties.defaults();
    private final CandidateFilter filter = mock(CandidateFilter.class);
    private final CombinationEngine engine = new CombinationEngine(props, new CourseScorer(props.score()));
    private final ConditionValidator validator = new ConditionValidator(TestFixtures.REGIONS, props.maxTripNights());
    private final CourseRecommendService service = new CourseRecommendService(
            filter, engine, TestFixtures.verifier(TestFixtures.NO_ROUTE_API, props, engine),
            TestFixtures.filler(TestFixtures.NO_PLACE_API, engine),
            TestFixtures.scheduleTravel(TestFixtures.NO_ROUTE_API, props),
            validator, TestFixtures.PREFERENCE_TAGS, TestFixtures.store(), props, clock, new SearchReportStore());
    private final TradeOffAdvisor advisor = new TradeOffAdvisor(service,
            new CourseSelector(props.score().diversityPenalty()), TestFixtures.REGIONS, props, clock, validator);

    /** 강릉에는 하루 뒤 숙소와 예산보다 비싼 숙소만 있고, 이웃한 강원에는 맞는 숙소가 있다. */
    private void stubProducts() {
        Product later = stay(DAY2.atTime(15, 0), DAY3.atTime(11, 0), 100_000, 150_000);
        Product pricey = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 340_000, 500_000);
        Product gangwon = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 120_000, 200_000);
        Map<String, List<Product>> byRegion = Map.of("GANGNEUNG", List.of(later, pricey), "GANGWON", List.of(gangwon));
        when(filter.isCurrent(any())).thenReturn(true);
        when(filter.searchRegions(any())).thenAnswer(inv -> {
            SearchSpec spec = inv.getArgument(0);
            List<String> regions = new ArrayList<>(List.of(spec.region()));
            if (spec.includeNeighbors()) {
                regions.addAll(TestFixtures.REGIONS.neighbors(spec.region()));
            }
            return regions;
        });
        when(filter.findCandidates(any(), anyString())).thenAnswer(inv -> {
            SearchSpec spec = inv.getArgument(0);
            return byRegion.getOrDefault(inv.<String>getArgument(1), List.of()).stream()
                    .filter(p -> !p.getStartAt().isBefore(spec.windowFrom()) && !p.getEndAt().isAfter(spec.windowTo()))
                    .filter(p -> p.getTransferPrice() <= spec.budget())
                    .toList();
        });
    }

    private static RecommendRequest request(List<String> fixed) {
        return new RecommendRequest(DAY1, DAY2, null, 2, 300_000, "GANGNEUNG", List.of(), List.of(), 0,
                List.of(), null, fixed);
    }

    @Test
    void 날짜_지역_예산을_하나씩_바꿔_코스가_나오는_대안을_알려준다() {
        stubProducts();

        TradeOffResponse response = advisor.suggest(request(List.of()), null);

        assertThat(response.currentCourses()).isZero();
        assertThat(response.suggestions()).extracting(TradeOff::kind).containsExactly("DATES", "REGION", "BUDGET");
        assertThat(response.suggestions()).extracting(TradeOff::label)
                .containsExactly("하루 늦추면 (12/27~12/28)", "강원으로 바꾸면", "예산이 4만 원 모자라요. 34만 원으로 늘리면");
        TradeOff later = response.suggestions().get(0);
        assertThat(later.request().startDate()).isEqualTo(DAY2);
        assertThat(later.request().region()).isEqualTo("GANGNEUNG");
        assertThat(later.courseCount()).isEqualTo(1);
        assertThat(later.lowestPrice()).isEqualTo(100_000);
        // 36만 원(+20%)이 아니라 코스가 나오는 가장 작은 예산
        assertThat(response.suggestions().get(2).request().budget()).isEqualTo(340_000);
        assertThat(response.suggestions().get(2).lowestPrice()).isEqualTo(340_000);
    }

    @Test
    void 고정한_조건은_바꾸자고_하지_않는다() {
        stubProducts();

        TradeOffResponse response = advisor.suggest(request(List.of("dates", "budget")), null);

        assertThat(response.suggestions()).extracting(TradeOff::kind).containsExactly("REGION");
    }

    @Test
    void 코스가_충분하면_대안을_찾지_않는다() {
        when(filter.isCurrent(any())).thenReturn(true);
        when(filter.searchRegions(any())).thenReturn(List.of("GANGNEUNG"));
        List<Product> many = List.of(
                stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000),
                stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 110_000, 150_000),
                stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 120_000, 150_000));
        when(filter.findCandidates(any(), anyString())).thenReturn(many);

        TradeOffResponse response = advisor.suggest(request(List.of()), null);

        assertThat(response.currentCourses()).isEqualTo(3);
        assertThat(response.suggestions()).isEmpty();
        assertThat(response.probes()).isEqualTo(1);
    }

    @Test
    void 받침에_맞춰_로와_으로를_붙인다() {
        assertThat(TradeOffAdvisor.withRo("강원")).isEqualTo("강원으로");
        assertThat(TradeOffAdvisor.withRo("서울")).isEqualTo("서울로");
        assertThat(TradeOffAdvisor.withRo("부산")).isEqualTo("부산으로");
        assertThat(TradeOffAdvisor.withRo("제주")).isEqualTo("제주로");
    }
}
