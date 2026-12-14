package com.tripit.course;

import static com.tripit.support.TestFixtures.activity;
import static com.tripit.support.TestFixtures.stay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tripit.ai.parse.ConditionValidator;
import com.tripit.common.error.InvalidRequestException;
import com.tripit.condition.CourseConditions;
import com.tripit.course.cache.RecommendResultStore;
import com.tripit.course.cache.RecommendSession;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.CourseItemDto;
import com.tripit.course.dto.RecommendResponse;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseScorer;
import com.tripit.course.product.Product;
import com.tripit.external.ExternalApiException;
import com.tripit.external.route.RouteClient;
import com.tripit.support.TestFixtures;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 노션 15장 "예외 정책 테스트": 후보 0개일 때 완화 순서와 relaxed 값, "어디든" 지역 탐색.
 */
class CourseRecommendServiceTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);
    private static final LocalDate DAY2 = DAY1.plusDays(1);

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-11T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    private final CourseProperties props = CourseProperties.defaults();
    private final CandidateFilter filter = mock(CandidateFilter.class);
    private final CombinationEngine engine = new CombinationEngine(props, new CourseScorer(props.score()));
    private final RecommendResultStore store = TestFixtures.store();
    private final CourseRecommendService service = service(TestFixtures.NO_ROUTE_API);

    private CourseRecommendService service(RouteClient routeClient) {
        return new CourseRecommendService(
                filter, engine, TestFixtures.verifier(routeClient, props, engine),
                TestFixtures.filler(TestFixtures.NO_PLACE_API, engine),
                TestFixtures.scheduleTravel(routeClient, props),
                new ConditionValidator(TestFixtures.REGIONS, props.maxTripNights()), TestFixtures.PREFERENCE_TAGS,
                store, props, clock);
    }

    private static CourseConditions conditions(String region, int budget) {
        return new CourseConditions(DAY1, DAY2, 2, budget, region, List.of(), List.of(), 0);
    }

    /** 탐색 조건(SearchSpec)에 따라 후보를 돌려주는 가짜 필터. */
    private void stubFilter(Map<String, List<Product>> productsByRegion, List<String> anywhereRegions) {
        when(filter.isCurrent(any())).thenReturn(true);
        when(filter.searchRegions(any())).thenAnswer(inv -> {
            SearchSpec spec = inv.getArgument(0);
            if (spec.region() == null) {
                return anywhereRegions;
            }
            List<String> regions = new java.util.ArrayList<>(List.of(spec.region()));
            if (spec.includeNeighbors()) {
                regions.addAll(TestFixtures.REGIONS.neighbors(spec.region()));
            }
            return regions;
        });
        when(filter.findCandidates(any(), anyString())).thenAnswer(inv -> {
            SearchSpec spec = inv.getArgument(0);
            String region = inv.getArgument(1);
            return productsByRegion.getOrDefault(region, List.of()).stream()
                    .filter(p -> !p.getStartAt().isBefore(spec.windowFrom()) && !p.getEndAt().isAfter(spec.windowTo()))
                    .filter(p -> p.getTransferPrice() <= spec.budget())
                    .toList();
        });
    }

    @Test
    void 후보가_있으면_완화하지_않는다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
        Product surf = activity(DAY2.atTime(13, 0), DAY2.atTime(15, 0), 50_000, 80_000);
        stubFilter(Map.of("GANGNEUNG", List.of(hotel, surf)), List.of());

        RecommendResponse response = service.recommend(conditions("GANGNEUNG", 300_000));

        assertThat(response.relaxed()).isNull();
        assertThat(response.nextAction()).isNull();
        assertThat(response.requestId()).startsWith("rec-20261211-");
        assertThat(response.courses()).extracting(CourseDto::rank).containsExactly(1, 2, 3);
        CourseDto full = response.courses().get(0); // 숙소만 있는 코스보다 숙소 + 체험이 앞선다
        assertThat(full.items()).extracting(CourseItemDto::productId).containsExactly(hotel.getId(), surf.getId());
        assertThat(full.items()).extracting(CourseItemDto::dayNo).containsExactly(1, 2);
        assertThat(full.totalPrice()).isEqualTo(150_000);
        assertThat(full.travelEstimated()).isTrue();
        assertThat(service.findSession(response.requestId())).map(RecommendSession::response).contains(response);
    }

    @Test
    void 날짜_완화로_찾으면_거기서_멈춘다() {
        // 요청보다 하루 뒤 상품만 있음
        Product hotel = stay(DAY2.atTime(15, 0), DAY2.plusDays(1).atTime(11, 0), 100_000, 150_000);
        stubFilter(Map.of("GANGNEUNG", List.of(hotel)), List.of());

        RecommendResponse response = service.recommend(conditions("GANGNEUNG", 300_000));

        assertThat(response.relaxed()).containsExactly("DATE_PLUS_MINUS_1");
        assertThat(response.courses().get(0).startDate()).isEqualTo(DAY2);
    }

    @Test
    void 날짜_다음은_인접_지역() {
        // 강릉에는 없고 인접한 강원에만 있음
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
        stubFilter(Map.of("GANGWON", List.of(hotel)), List.of());

        RecommendResponse response = service.recommend(conditions("GANGNEUNG", 300_000));

        assertThat(response.relaxed()).containsExactly("DATE_PLUS_MINUS_1", "NEARBY_REGION");
        assertThat(response.courses()).hasSize(1);
    }

    @Test
    void 마지막은_예산_10퍼센트() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 105_000, 150_000);
        stubFilter(Map.of("GANGNEUNG", List.of(hotel)), List.of());

        RecommendResponse response = service.recommend(conditions("GANGNEUNG", 100_000));

        assertThat(response.relaxed()).containsExactly("DATE_PLUS_MINUS_1", "NEARBY_REGION", "BUDGET_PLUS_10");
        assertThat(response.courses()).hasSize(1);
    }

    @Test
    void 지역이_어디든이면_인접_지역_단계는_건너뛴다() {
        stubFilter(Map.of(), List.of("BUSAN", "GANGNEUNG", "JEJU"));

        RecommendResponse response = service.recommend(conditions(null, 100_000));

        assertThat(response.relaxed()).containsExactly("DATE_PLUS_MINUS_1", "BUDGET_PLUS_10");
    }

    @Test
    void 끝까지_없으면_양도_구해요_게시판으로_안내() {
        stubFilter(Map.of(), List.of());

        RecommendResponse response = service.recommend(conditions("GANGNEUNG", 100_000));

        assertThat(response.courses()).isEmpty();
        assertThat(response.nextAction()).isEqualTo(CourseRecommendService.NEXT_ACTION_WANTED_POST);
    }

    @Test
    void 어디든이면_코스_하나는_한_지역_안에서만_만든다() {
        Map<String, List<Product>> byRegion = new HashMap<>();
        Product busanHotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 200_000);
        busanHotel.setRegionCode("BUSAN");
        Product jejuSurf = activity(DAY2.atTime(13, 0), DAY2.atTime(15, 0), 30_000, 60_000);
        jejuSurf.setRegionCode("JEJU");
        byRegion.put("BUSAN", List.of(busanHotel));
        byRegion.put("JEJU", List.of(jejuSurf));
        stubFilter(byRegion, List.of("BUSAN", "JEJU"));

        RecommendResponse response = service.recommend(conditions(null, 500_000));

        assertThat(response.courses()).hasSize(2);
        assertThat(response.courses()).allSatisfy(course -> assertThat(course.items()).hasSize(1));
    }

    @Test
    void 같은_조건이면_탐색하지_않고_캐시에서_새_requestId로_돌려준다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
        stubFilter(Map.of("GANGNEUNG", List.of(hotel)), List.of());

        RecommendResponse first = service.recommend(conditions("GANGNEUNG", 300_000));
        RecommendResponse second = service.recommend(conditions("GANGNEUNG", 300_000));

        assertThat(second.requestId()).isNotEqualTo(first.requestId());
        assertThat(second.courses()).isEqualTo(first.courses());
        verify(filter, times(1)).findCandidates(any(), anyString());
        assertThat(service.findSession(second.requestId())).isPresent();
    }

    @Test
    void 추천한_상품이_팔리면_캐시를_쓰지_않고_다시_탐색한다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
        Product other = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 120_000, 150_000);
        List<Product> onSale = new java.util.ArrayList<>(List.of(hotel, other));
        stubFilter(Map.of("GANGNEUNG", onSale), List.of());
        service.recommend(conditions("GANGNEUNG", 300_000));

        onSale.remove(hotel); // 판매 완료
        when(filter.isCurrent(any())).thenReturn(false);
        RecommendResponse after = service.recommend(conditions("GANGNEUNG", 300_000));

        assertThat(after.courses()).flatExtracting(CourseDto::items).extracting(CourseItemDto::productId)
                .containsOnly(other.getId());
    }

    @Test
    void 경로_API가_실패하면_fallback이고_캐시하지_않는다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
        Product surf = activity(DAY2.atTime(13, 0), DAY2.atTime(15, 0), 50_000, 80_000);
        stubFilter(Map.of("GANGNEUNG", List.of(hotel, surf)), List.of());
        RouteClient failing = new RouteClient() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public int drivingMinutes(double fromLat, double fromLng, double toLat, double toLng) {
                throw new ExternalApiException(ExternalApiException.Kind.TIMEOUT, "타임아웃");
            }
        };
        CourseRecommendService withFailingRoute = service(failing);

        RecommendResponse response = withFailingRoute.recommend(conditions("GANGNEUNG", 300_000));
        withFailingRoute.recommend(conditions("GANGNEUNG", 300_000));

        assertThat(response.fallback()).isTrue();
        assertThat(response.courses().get(0).travelEstimated()).isTrue();
        verify(filter, times(2)).findCandidates(any(), anyString()); // 캐시하지 않아 두 번 탐색
    }

    @Test
    void 조건_캐시_키는_목록_순서와_무관하다() {
        CourseConditions a = new CourseConditions(DAY1, DAY2, 2, 300_000, "GANGNEUNG",
                List.of(com.tripit.condition.ProductType.STAY, com.tripit.condition.ProductType.TICKET), List.of("바다", "맛집"), 0);
        CourseConditions b = new CourseConditions(DAY1, DAY2, 2, 300_000, "GANGNEUNG",
                List.of(com.tripit.condition.ProductType.TICKET, com.tripit.condition.ProductType.STAY), List.of("맛집", "바다"), 0);

        assertThat(CourseRecommendService.conditionKey(DAY1, a)).isEqualTo(CourseRecommendService.conditionKey(DAY1, b));
        assertThat(CourseRecommendService.conditionKey(DAY1, a)).isNotEqualTo(CourseRecommendService.conditionKey(DAY2, a));
    }

    @Test
    void 필수_값이_없거나_업무_규칙에_어긋나면_400() {
        CourseConditions noBudget = new CourseConditions(DAY1, DAY2, 2, null, null, null, null, null);
        CourseConditions reversed = new CourseConditions(DAY2, DAY1, 2, 100_000, null, null, null, null);

        assertThatThrownBy(() -> service.recommend(noBudget)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.recommend(reversed)).isInstanceOf(InvalidRequestException.class);
    }
}
