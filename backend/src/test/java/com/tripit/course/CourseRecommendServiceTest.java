package com.tripit.course;

import static com.tripit.support.TestFixtures.activity;
import static com.tripit.support.TestFixtures.stay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tripit.ai.parse.ConditionValidator;
import com.tripit.common.error.InvalidRequestException;
import com.tripit.common.error.NotFoundException;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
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
import java.util.Set;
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
                store, props, clock, new SearchReportStore());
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

    private static CourseConditions wishes(List<String> avoid, String pace, List<String> fixed) {
        return conditions("GANGNEUNG", 300_000).withWishes(avoid, pace, fixed);
    }

    @Test
    void 피하고_싶은_취향과_맞는_매물은_후보에서_뺀다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
        Product hiking = activity(DAY2.atTime(9, 0), DAY2.atTime(12, 0), 30_000, 60_000);
        hiking.setTitle("대관령 등산 트레킹");
        Product cafe = activity(DAY2.atTime(13, 0), DAY2.atTime(15, 0), 20_000, 40_000);
        cafe.setTitle("안목 카페 투어");
        stubFilter(Map.of("GANGNEUNG", List.of(hotel, hiking, cafe)), List.of());

        RecommendResponse response = service.recommend(wishes(List.of("산"), null, List.of()));

        assertThat(response.courses()).isNotEmpty();
        assertThat(response.courses()).flatExtracting(CourseDto::items).extracting(CourseItemDto::productId)
                .doesNotContain(hiking.getId()).contains(cafe.getId());
    }

    @Test
    void 꼭_할_활동은_모든_코스에_들어간다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
        Product surf = activity(DAY2.atTime(13, 0), DAY2.atTime(15, 0), 70_000, 80_000);
        surf.setTitle("경포 서핑 강습 2인");
        Product museum = activity(DAY2.atTime(9, 0), DAY2.atTime(11, 0), 10_000, 40_000);
        museum.setTitle("사천 목공예 미술관 입장권");
        stubFilter(Map.of("GANGNEUNG", List.of(hotel, surf, museum)), List.of());

        RecommendResponse normal = service.recommend(conditions("GANGNEUNG", 300_000));
        RecommendResponse required = service.recommend(conditions("GANGNEUNG", 300_000).withMusts(List.of("서핑"), null));

        assertThat(normal.courses()).anySatisfy(course ->
                assertThat(course.items()).extracting(CourseItemDto::productId).doesNotContain(surf.getId()));
        assertThat(required.courses()).isNotEmpty().allSatisfy(course ->
                assertThat(course.items()).extracting(CourseItemDto::productId).contains(surf.getId()));
    }

    @Test
    void 중심_매물은_모든_코스에_들어가고_지역과_날짜는_그_매물로_정한다() {
        Product cheapHotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 50_000, 150_000);
        Product oceanView = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 92_000, 160_000);
        Product night = activity(DAY1.atTime(19, 0), DAY1.atTime(21, 0), 20_000, 30_000);
        Product museum = activity(DAY2.atTime(12, 0), DAY2.atTime(14, 0), 15_000, 30_000);
        stubFilter(Map.of("GANGNEUNG", List.of(cheapHotel, oceanView, night, museum)), List.of());
        when(filter.findSellable(eq(List.of(oceanView.getId())), any())).thenReturn(List.of(oceanView));

        // 지역과 날짜를 말하지 않고 "둘이 20만 원"만
        CourseConditions said = new CourseConditions(null, null, 2, 200_000, null, List.of(), List.of(), 0);
        RecommendResponse response = service.recommend(said, null, null, oceanView.getId());

        assertThat(response.courses()).isNotEmpty().allSatisfy(course ->
                assertThat(course.items()).extracting(CourseItemDto::productId).contains(oceanView.getId()));
        assertThat(response.courses()).allSatisfy(course -> assertThat(course.totalPrice()).isLessThanOrEqualTo(200_000));
        CourseConditions used = store.findSession(response.requestId()).orElseThrow().conditions();
        assertThat(used.region()).isEqualTo("GANGNEUNG");
        assertThat(used.startDate()).isEqualTo(DAY1);
        assertThat(used.endDate()).isEqualTo(DAY2);
        assertThat(used.fixedFields()).contains("dates", "region");

        CourseDto first = response.courses().get(0);
        assertThatThrownBy(() -> service.replaceItem(response.requestId(), first.rank(), oceanView.getId(), Set.of(), null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("중심 매물");
    }

    @Test
    void 쓸_수_없는_중심_매물이면_알린다() {
        stubFilter(Map.of(), List.of());
        when(filter.findSellable(any(), any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.recommend(conditions(null, 200_000), null, null, 999L))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void 바다는_좋은데_서핑만_싫으면_서핑만_뺀다() {
        Product surf = activity(DAY2.atTime(13, 0), DAY2.atTime(15, 0), 30_000, 80_000);
        surf.setTitle("경포 서핑 강습 2인");
        Product yacht = activity(DAY2.atTime(9, 0), DAY2.atTime(11, 0), 40_000, 60_000);
        yacht.setTitle("주문진 바다 요트 투어 2인");
        stubFilter(Map.of("GANGNEUNG", List.of(surf, yacht)), List.of());

        RecommendResponse response = service.recommend(new CourseConditions(DAY1, DAY2, 2, 300_000, "GANGNEUNG",
                List.of(), List.of("바다"), 0, List.of("서핑"), null, null));

        assertThat(response.courses()).flatExtracting(CourseDto::items).extracting(CourseItemDto::productId)
                .doesNotContain(surf.getId()).contains(yacht.getId());
    }

    @Test
    void 모든_밤에_숙소가_필요하면_숙소_없는_코스는_내지_않는다() {
        // 숙박권이 예산을 넘어 숙소 없는 코스만 만들 수 있음
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 280_000, 300_000);
        Product morning = activity(DAY2.atTime(12, 0), DAY2.atTime(13, 0), 20_000, 40_000);
        Product afternoon = activity(DAY2.atTime(14, 0), DAY2.atTime(15, 0), 20_000, 40_000);
        stubFilter(Map.of("GANGNEUNG", List.of(hotel, morning, afternoon)), List.of());

        CourseConditions tight = conditions("GANGNEUNG", 290_000).withWishes(List.of(), null, List.of("budget"));
        RecommendResponse normal = service.recommend(tight);
        RecommendResponse allNights = service.recommend(tight.withMusts(List.of(), CourseConditions.ALL_NIGHTS));

        assertThat(normal.courses()).anySatisfy(course ->
                assertThat(course.items()).extracting(CourseItemDto::productId).doesNotContain(hotel.getId()));
        assertThat(allNights.courses()).allSatisfy(course ->
                assertThat(course.items()).extracting(CourseItemDto::productId).contains(hotel.getId()));
    }

    @Test
    void 여유롭게는_하루에_체험을_하나만_넣는다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
        Product morning = activity(DAY2.atTime(12, 0), DAY2.atTime(13, 0), 20_000, 40_000);
        Product afternoon = activity(DAY2.atTime(14, 0), DAY2.atTime(15, 0), 20_000, 40_000);
        stubFilter(Map.of("GANGNEUNG", List.of(hotel, morning, afternoon)), List.of());

        RecommendResponse normal = service.recommend(conditions("GANGNEUNG", 300_000));
        RecommendResponse relaxed = service.recommend(wishes(List.of(), "RELAXED", List.of()));

        assertThat(normal.courses().get(0).items()).hasSize(3);
        assertThat(relaxed.courses()).allSatisfy(course -> assertThat(course.items()).hasSizeLessThanOrEqualTo(2));
    }

    @Test
    void 고정한_조건은_완화하지_않는다() {
        // 요청보다 하루 뒤 상품만 있는데 날짜를 고정함
        Product hotel = stay(DAY2.atTime(15, 0), DAY2.plusDays(1).atTime(11, 0), 100_000, 150_000);
        stubFilter(Map.of("GANGNEUNG", List.of(hotel)), List.of());

        RecommendResponse response = service.recommend(wishes(List.of(), null, List.of("dates")));

        assertThat(response.relaxed()).doesNotContain("DATE_PLUS_MINUS_1");
        assertThat(response.courses()).isEmpty();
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
    void 업무_규칙에_어긋나면_400() {
        CourseConditions reversed = new CourseConditions(DAY2, DAY1, 2, 100_000, null, null, null, null);
        CourseConditions past = new CourseConditions(null, LocalDate.of(2026, 12, 10), null, null, null, null, null, null);

        assertThatThrownBy(() -> service.recommend(reversed)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.recommend(past)).isInstanceOf(InvalidRequestException.class);
    }

    private static CourseConditions only(LocalDate start, LocalDate end, Integer budget, String region, List<ProductType> types) {
        return new CourseConditions(start, end, null, budget, region, types, null, null);
    }

    @Test
    void 날짜가_없으면_매물이_있는_날짜로_1박_2일_코스를_만든다() {
        LocalDate later = DAY1.plusDays(9);
        Product hotel = stay(later.atTime(15, 0), later.plusDays(1).atTime(11, 0), 100_000, 150_000);
        Product surf = activity(later.plusDays(1).atTime(13, 0), later.plusDays(1).atTime(15, 0), 50_000, 80_000);
        Product alone = activity(DAY1.atTime(13, 0), DAY1.atTime(15, 0), 50_000, 60_000);
        stubFilter(Map.of("GANGNEUNG", List.of(hotel, surf, alone)), List.of());

        RecommendResponse response = service.recommend(only(null, null, null, "GANGNEUNG", null));

        CourseDto best = response.courses().get(0);
        assertThat(best.startDate()).isEqualTo(later);
        assertThat(best.endDate()).isEqualTo(later.plusDays(1));
        assertThat(best.items()).extracting(CourseItemDto::productId).containsExactly(hotel.getId(), surf.getId());
        assertThat(response.relaxed()).isNull();
    }

    @Test
    void 날짜_없이_기간만_정하면_그_길이로_찾는다() {
        Product twoNights = stay(DAY1.atTime(15, 0), DAY1.plusDays(2).atTime(11, 0), 100_000, 150_000);
        Product surf = activity(DAY2.atTime(13, 0), DAY2.atTime(15, 0), 50_000, 80_000);
        stubFilter(Map.of("GANGNEUNG", List.of(twoNights, surf)), List.of());
        CourseConditions anytime = only(null, null, null, "GANGNEUNG", null);

        assertThat(service.recommend(anytime, 0, null).courses()).allSatisfy(c -> assertThat(c.endDate()).isEqualTo(c.startDate()));
        assertThat(service.recommend(anytime, 2, null).courses().get(0).items()).hasSize(2);
    }

    @Test
    void 기간도_정하지_않았고_1박_코스가_없으면_더_긴_코스를_찾는다() {
        Product twoNights = stay(DAY1.atTime(15, 0), DAY1.plusDays(2).atTime(11, 0), 100_000, 150_000);
        stubFilter(Map.of("GANGNEUNG", List.of(twoNights)), List.of());

        assertThat(service.recommend(only(null, null, null, "GANGNEUNG", null)).courses()).singleElement()
                .satisfies(c -> assertThat(c.endDate()).isEqualTo(DAY1.plusDays(2)));
        assertThat(service.recommend(only(null, null, null, "GANGNEUNG", null), 1, null).courses()).isEmpty();
    }

    @Test
    void 날짜를_하나만_정하면_1박으로_보고_숙박을_뺐으면_당일로_본다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
        Product surf = activity(DAY2.atTime(13, 0), DAY2.atTime(15, 0), 50_000, 80_000);
        stubFilter(Map.of("GANGNEUNG", List.of(hotel, surf)), List.of());

        for (CourseConditions c : List.of(only(DAY1, null, null, "GANGNEUNG", null), only(null, DAY2, null, "GANGNEUNG", null))) {
            CourseDto course = service.recommend(c).courses().get(0);
            assertThat(List.of(course.startDate(), course.endDate())).containsExactly(DAY1, DAY2);
        }
        CourseDto dayTrip = service.recommend(only(DAY2, null, null, "GANGNEUNG", List.of(ProductType.EXPERIENCE))).courses().get(0);
        assertThat(dayTrip.endDate()).isEqualTo(DAY2);
    }

    @Test
    void 날짜와_예산이_없으면_늘릴_조건도_없다() {
        stubFilter(Map.of(), List.of());

        assertThat(service.recommend(only(null, null, null, "GANGNEUNG", null)).relaxed()).containsExactly("NEARBY_REGION");
        assertThat(service.recommend(only(null, null, 100_000, null, null)).relaxed()).containsExactly("BUDGET_PLUS_10");
    }

    @Test
    void 아무_조건도_없으면_매번_무작위로_3개를_고르고_캐시하지_않는다() {
        List<Product> products = new java.util.ArrayList<>();
        for (int day = 0; day < 20; day++) {
            LocalDate date = DAY1.plusDays(day);
            products.add(activity(date.atTime(10, 0), date.atTime(12, 0), 10_000, 20_000));
            products.add(stay(date.atTime(15, 0), date.plusDays(1).atTime(11, 0), 50_000, 90_000));
        }
        stubFilter(Map.of("GANGNEUNG", products), List.of());
        when(filter.randomRegions(any())).thenReturn(List.of("GANGNEUNG"));
        CourseConditions nothing = only(null, null, null, null, null);

        Set<List<LocalDate>> seen = new java.util.HashSet<>();
        for (int i = 0; i < 10; i++) {
            RecommendResponse response = service.recommend(nothing);
            assertThat(response.courses()).hasSize(3);
            seen.add(response.courses().stream().map(CourseDto::startDate).toList());
        }
        assertThat(seen).hasSizeGreaterThan(1);
        verify(filter, times(10)).findCandidates(any(), anyString());
    }

    @Test
    void 날짜_없이_추천받은_코스도_매물_하나를_바꾼다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
        Product other = stay(DAY1.atTime(16, 0), DAY2.atTime(11, 0), 110_000, 150_000);
        Product nextDay = stay(DAY2.atTime(15, 0), DAY2.plusDays(1).atTime(11, 0), 10_000, 150_000);
        stubFilter(Map.of("GANGNEUNG", List.of(nextDay, hotel, other)), List.of());
        RecommendResponse response = service.recommend(only(null, null, null, "GANGNEUNG", null));
        CourseDto course = response.courses().stream().filter(c -> c.items().size() == 1
                && c.items().get(0).productId().equals(hotel.getId())).findFirst().orElseThrow();

        CourseDto changed = service.replaceItem(response.requestId(), course.rank(), hotel.getId(), Set.of(), null);

        assertThat(changed.startDate()).isEqualTo(course.startDate());
        assertThat(changed.items()).extracting(CourseItemDto::productId).containsExactly(other.getId());
    }
}
