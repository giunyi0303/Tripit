package com.tripit.course.travel;

import static com.tripit.support.TestFixtures.product;
import static com.tripit.support.TestFixtures.stay;
import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.condition.ProductType;
import com.tripit.course.CourseProperties;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.engine.CourseScorer;
import com.tripit.course.engine.EngineInput;
import com.tripit.course.product.Product;
import com.tripit.external.ExternalApiException;
import com.tripit.external.route.RouteClient;
import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import org.junit.jupiter.api.Test;

/**
 * 이동시간 검증: 실제 이동시간으로 맞지 않는 코스를 빼고 다음 후보로 바꾸는지, 실패하면 추정치로 넘어가는지.
 */
class TravelTimeVerifierTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);
    private static final LocalDate DAY2 = DAY1.plusDays(1);

    private final CourseProperties props = CourseProperties.defaults();
    private final CombinationEngine engine = new CombinationEngine(props, new CourseScorer(props.score()));

    /** 같은 날 체험 둘 (간격 1시간, 직선 약 10km → 추정 20분이라 엔진은 통과시킴) + 숙소 */
    private final Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000);
    private final Product surf = product(ProductType.EXPERIENCE, DAY2.atTime(11, 0), DAY2.atTime(13, 0), 40_000, 80_000,
            37.75, 128.88);
    private final Product yacht = product(ProductType.EXPERIENCE, DAY2.atTime(14, 0), DAY2.atTime(16, 0), 40_000, 80_000,
            37.84, 128.88);

    private List<CourseCandidate> ranked() {
        return engine.search(new EngineInput(DAY1, DAY2, 500_000, List.of(hotel, surf, yacht), false, Set.of(),
                props.maxNodes())).courses();
    }

    private static RouteClient route(IntSupplier minutes, AtomicInteger calls) {
        return new RouteClient() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public int drivingMinutes(double fromLat, double fromLng, double toLat, double toLng) {
                calls.incrementAndGet();
                return minutes.getAsInt();
            }
        };
    }

    @Test
    void 키가_없으면_부르지_않고_추정치로_통과시킨다() {
        TravelTimeVerifier verifier = TestFixtures.verifier(TestFixtures.NO_ROUTE_API, props, engine);

        TravelTimeVerifier.Verification v = verifier.select(ranked(), 3);

        assertThat(v.selected()).hasSize(3);
        assertThat(v.stats().apiCalls()).isZero();
        TravelTimeVerifier.CourseTravel first = v.travelOf(v.selected().get(0).course());
        assertThat(first.estimated()).isTrue();
        assertThat(first.failed()).isFalse();
    }

    @Test
    void 실제_이동시간이_체험_사이_간격보다_길면_빼고_다음_후보로_바꾼다() {
        AtomicInteger calls = new AtomicInteger();
        TravelTimeVerifier verifier = TestFixtures.verifier(route(() -> 90, calls), props, engine); // 모든 구간 90분

        TravelTimeVerifier.Verification v = verifier.select(ranked(), 3);

        assertThat(v.rejectedCount()).isPositive();
        assertThat(v.selected()).allSatisfy(s ->
                assertThat(s.course().products().containsAll(List.of(surf, yacht))).isFalse());
        TravelTimeVerifier.CourseTravel first = v.travelOf(v.selected().get(0).course());
        assertThat(first.estimated()).isFalse();
        assertThat(calls.get()).isPositive();
    }

    @Test
    void 이동시간이_맞으면_그대로_두고_구간별_이동시간을_채운다() {
        TravelTimeVerifier verifier = TestFixtures.verifier(route(() -> 25, new AtomicInteger()), props, engine);

        TravelTimeVerifier.Verification v = verifier.select(ranked(), 3);

        CourseCandidate top = v.selected().get(0).course();
        assertThat(top.products()).containsExactlyInAnyOrder(hotel, surf, yacht);
        TravelTimeVerifier.CourseTravel travel = v.travelOf(top);
        assertThat(travel.minutesFromPrev()).containsEntry(yacht.getId(), 25).containsEntry(surf.getId(), 25);
        assertThat(travel.minutesFromPrev()).doesNotContainKey(hotel.getId()); // 첫날 첫 장소
        assertThat(v.rejectedCount()).isZero();
    }

    @Test
    void 호출이_실패하면_직선거리로_추정하고_failed로_표시한다() {
        RouteClient failing = route(() -> {
            throw new ExternalApiException(ExternalApiException.Kind.TIMEOUT, "타임아웃");
        }, new AtomicInteger());
        TravelTimeVerifier verifier = TestFixtures.verifier(failing, props, engine);

        TravelTimeVerifier.Verification v = verifier.select(ranked(), 3);

        TravelTimeVerifier.CourseTravel first = v.travelOf(v.selected().get(0).course());
        assertThat(first.estimated()).isTrue();
        assertThat(first.failed()).isTrue();
        assertThat(v.rejectedCount()).isZero(); // 추정치로는 빼지 않는다
        assertThat(v.stats().failures()).isPositive();
    }

    @Test
    void 성공한_구간은_캐시해서_다시_부르지_않는다() {
        AtomicInteger calls = new AtomicInteger();
        TravelTimeService service = TestFixtures.travelTimes(route(() -> 30, calls), props);
        TravelTimeService.LegKey key = service.key(surf, yacht);

        service.lookup(List.of(key), java.time.Duration.ofSeconds(1), true);
        TravelTimeService.Lookup second = service.lookup(List.of(key), java.time.Duration.ofSeconds(1), true);

        assertThat(calls.get()).isEqualTo(1);
        assertThat(second.times().get(key).source()).isEqualTo(TravelTimeService.Source.CACHE);
        assertThat(second.stats().cacheHits()).isEqualTo(1);
    }
}
