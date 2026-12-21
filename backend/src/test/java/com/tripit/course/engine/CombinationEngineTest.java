package com.tripit.course.engine;

import static com.tripit.support.TestFixtures.activity;
import static com.tripit.support.TestFixtures.product;
import static com.tripit.support.TestFixtures.stay;
import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.condition.ProductType;
import com.tripit.course.CourseProperties;
import com.tripit.course.product.Product;
import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 노션 15장 "조합 엔진 단위 테스트".
 */
class CombinationEngineTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);
    private static final LocalDate DAY2 = DAY1.plusDays(1);

    private final CourseProperties props = CourseProperties.defaults();
    private final CombinationEngine engine = new CombinationEngine(props, new CourseScorer(props.score()));

    private EngineResult search(LocalDate start, LocalDate end, int budget, List<Product> candidates) {
        return engine.search(new EngineInput(start, end, budget, candidates, false, Set.of(), props.maxNodes()));
    }

    private static boolean together(EngineResult result, Product a, Product b) {
        return result.courses().stream().anyMatch(c -> c.products().contains(a) && c.products().contains(b));
    }

    private static LocalDateTime at(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute);
    }

    @Test
    void 예산_딱_맞으면_통과() {
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);

        EngineResult result = search(DAY1, DAY2, 100_000, List.of(hotel));

        assertThat(result.courses()).hasSize(1);
        assertThat(result.courses().get(0).metrics().totalPrice()).isEqualTo(100_000);
    }

    @Test
    void 예산_1원_초과면_제외() {
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);

        assertThat(search(DAY1, DAY2, 99_999, List.of(hotel)).courses()).isEmpty();
    }

    @Test
    void 조합_합계가_예산을_넘으면_같이_담지_않는다() {
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product surf = activity(at(DAY2, 13, 0), at(DAY2, 15, 0), 50_000, 80_000);

        EngineResult result = search(DAY1, DAY2, 149_999, List.of(hotel, surf));

        assertThat(together(result, hotel, surf)).isFalse();
        assertThat(result.courses()).hasSize(2); // 각각 단독 코스는 가능
    }

    @Test
    void 체험_시간_1분_겹치면_제외() {
        Product a = activity(at(DAY1, 13, 0), at(DAY1, 15, 0), 30_000, 50_000);
        Product b = activity(at(DAY1, 14, 59), at(DAY1, 16, 0), 30_000, 50_000);

        assertThat(together(search(DAY1, DAY1, 500_000, List.of(a, b)), a, b)).isFalse();
    }

    @Test
    void 끝나는_시각과_시작_시각이_같으면_통과() {
        Product a = activity(at(DAY1, 13, 0), at(DAY1, 15, 0), 30_000, 50_000);
        Product b = activity(at(DAY1, 15, 0), at(DAY1, 16, 0), 30_000, 50_000);

        assertThat(together(search(DAY1, DAY1, 500_000, List.of(a, b)), a, b)).isTrue();
    }

    @Test
    void 체크아웃과_체험_시작이_같은_시각이면_통과() {
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product surf = activity(at(DAY2, 11, 0), at(DAY2, 13, 0), 50_000, 80_000);

        assertThat(together(search(DAY1, DAY2, 500_000, List.of(hotel, surf)), hotel, surf)).isTrue();
    }

    @Test
    void 체크아웃_전에_시작하는_체험은_제외() {
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product surf = activity(at(DAY2, 10, 59), at(DAY2, 13, 0), 50_000, 80_000);

        assertThat(together(search(DAY1, DAY2, 500_000, List.of(hotel, surf)), hotel, surf)).isFalse();
    }

    @Test
    void 체크인한_뒤의_저녁_체험은_밤_10시까지_넣는다() {
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product night = activity(at(DAY1, 20, 0), at(DAY1, 22, 0), 20_000, 40_000);
        Product tooLate = activity(at(DAY1, 20, 0), at(DAY1, 22, 1), 20_000, 40_000);
        Product duringCheckIn = activity(at(DAY1, 14, 0), at(DAY1, 16, 0), 20_000, 40_000);

        assertThat(together(search(DAY1, DAY2, 500_000, List.of(hotel, night)), hotel, night)).isTrue();
        assertThat(together(search(DAY1, DAY2, 500_000, List.of(hotel, tooLate)), hotel, tooLate)).isFalse();
        assertThat(together(search(DAY1, DAY2, 500_000, List.of(hotel, duringCheckIn)), hotel, duringCheckIn)).isFalse();
    }

    @Test
    void 연박하는_중간_날에는_오후에도_체험을_넣는다() {
        LocalDate day3 = DAY1.plusDays(2);
        Product hotel = stay(at(DAY1, 15, 0), at(day3, 11, 0), 100_000, 150_000);
        Product afternoon = activity(at(DAY2, 14, 0), at(DAY2, 18, 0), 20_000, 40_000);

        assertThat(together(search(DAY1, day3, 500_000, List.of(hotel, afternoon)), hotel, afternoon)).isTrue();
    }

    @Test
    void 매물_하나만_같은_자리의_다른_매물로_바꾼다() {
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product other = stay(at(DAY1, 16, 0), at(DAY2, 11, 0), 110_000, 150_000);
        Product expensive = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 400_000, 900_000);
        Product surf = activity(at(DAY2, 13, 0), at(DAY2, 15, 0), 50_000, 80_000);
        Product otherDay = activity(at(DAY1, 10, 0), at(DAY1, 12, 0), 10_000, 80_000);
        EngineInput input = new EngineInput(DAY1, DAY2, 300_000, List.of(hotel, other, expensive, surf, otherDay), false,
                Set.of(), 1_000);
        Set<Long> course = Set.of(hotel.getId(), surf.getId());

        assertThat(engine.replace(input, course, hotel.getId(), Set.of())).singleElement()
                .satisfies(c -> assertThat(c.productIds()).containsExactlyInAnyOrder(other.getId(), surf.getId()));
        assertThat(engine.replace(input, course, hotel.getId(), Set.of(other.getId()))).isEmpty();
        assertThat(engine.replace(input, course, surf.getId(), Set.of())).isEmpty(); // 다른 날 체험으로는 바꾸지 않는다
        assertThat(engine.replace(input, Set.of(hotel.getId(), -1L), hotel.getId(), Set.of())).isNull(); // 팔린 매물
    }

    @Test
    void 같은_밤에_숙박_2개는_제외() {
        Product a = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product b = stay(at(DAY1, 16, 0), at(DAY2, 10, 0), 90_000, 150_000);

        assertThat(together(search(DAY1, DAY2, 500_000, List.of(a, b)), a, b)).isFalse();
    }

    @Test
    void 연박은_밤을_이어서_차지하고_숙소를_바꾸는_조합도_가능() {
        LocalDate day3 = DAY1.plusDays(2);
        Product first = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product second = stay(at(DAY2, 15, 0), at(day3, 11, 0), 100_000, 150_000);

        EngineResult result = search(DAY1, day3, 500_000, List.of(first, second));

        assertThat(together(result, first, second)).isTrue();
        assertThat(result.courses().get(0).metrics().coveredNights()).isEqualTo(2);
    }

    @Test
    void 시각이_없는_숙박은_15시_체크인_11시_체크아웃으로_본다() {
        Product hotel = stay(DAY1.atStartOfDay(), DAY2.atStartOfDay(), 100_000, 150_000);
        Product morning = activity(at(DAY2, 10, 0), at(DAY2, 12, 0), 10_000, 20_000);
        Product afternoon = activity(at(DAY2, 11, 0), at(DAY2, 12, 0), 10_000, 20_000);

        EngineResult result = search(DAY1, DAY2, 500_000, List.of(hotel, morning, afternoon));

        assertThat(engine.effectiveStart(hotel)).isEqualTo(at(DAY1, 15, 0));
        assertThat(together(result, hotel, morning)).isFalse();
        assertThat(together(result, hotel, afternoon)).isTrue();
    }

    @Test
    void 당일_여행이면_숙박은_후보에서_빠진다() {
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product surf = activity(at(DAY1, 13, 0), at(DAY1, 15, 0), 50_000, 80_000);

        EngineResult result = search(DAY1, DAY1, 500_000, List.of(hotel, surf));

        assertThat(result.courses()).hasSize(1);
        assertThat(result.courses().get(0).products()).containsExactly(surf);
    }

    @Test
    void 같은_날_이동이_너무_멀면_제외() {
        Product near = activity(at(DAY1, 10, 0), at(DAY1, 12, 0), 30_000, 50_000);
        // 강릉에서 약 160km 떨어진 곳 (서울 근처)
        Product far = product(ProductType.EXPERIENCE, at(DAY1, 15, 0), at(DAY1, 17, 0), 30_000, 50_000, 37.55, 127.0);

        assertThat(together(search(DAY1, DAY1, 500_000, List.of(near, far)), near, far)).isFalse();
    }

    @Test
    void 같은_날_체험_사이_간격이_추정_이동시간보다_짧으면_제외() {
        // 약 20km 떨어진 두 체험. 추정 이동시간 = 20km × 1.3 ÷ 40km/h ≈ 39분
        Product a = product(ProductType.EXPERIENCE, at(DAY1, 10, 0), at(DAY1, 12, 0), 30_000, 50_000, 37.75, 128.88);
        Product tight = product(ProductType.EXPERIENCE, at(DAY1, 12, 30), at(DAY1, 14, 0), 30_000, 50_000, 37.93, 128.88);
        Product loose = product(ProductType.EXPERIENCE, at(DAY1, 13, 0), at(DAY1, 15, 0), 30_000, 50_000, 37.93, 128.88);

        EngineResult result = search(DAY1, DAY1, 500_000, List.of(a, tight, loose));

        assertThat(together(result, a, tight)).isFalse(); // 간격 30분 < 39분
        assertThat(together(result, a, loose)).isTrue();  // 간격 60분
    }

    @Test
    void 최저가_그리디_기준선은_싼_상품부터_제약을_지키며_담는다() {
        Product cheapStay = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 80_000, 90_000);    // 할인 11%
        Product bigDeal = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 250_000);    // 할인 60%, 같은 밤
        Product surf = activity(at(DAY2, 13, 0), at(DAY2, 15, 0), 30_000, 60_000);
        EngineInput input = new EngineInput(DAY1, DAY2, 200_000, List.of(cheapStay, bigDeal, surf), false, Set.of(),
                props.maxNodes());

        CourseCandidate greedy = engine.greedyCheapest(input);
        CourseCandidate best = engine.search(input).courses().get(0);

        assertThat(greedy.products()).containsExactlyInAnyOrder(surf, cheapStay); // 같은 밤이라 bigDeal은 못 담음
        assertThat(best.products()).containsExactlyInAnyOrder(surf, bigDeal);
        assertThat(best.score()).isGreaterThan(greedy.score());
    }

    @Test
    void 선호_태그를_더_많이_채운_코스가_앞선다() {
        // 바다와 야경을 원할 때: 오션뷰 호텔 + 서핑(바다만) vs 오션뷰 호텔 + 전망대(바다와 야경). 서핑과 전망대는 시간이 겹친다
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product surf = activity(at(DAY2, 13, 0), at(DAY2, 15, 0), 40_000, 60_000);
        Product view = activity(at(DAY2, 14, 0), at(DAY2, 16, 0), 40_000, 60_000);
        List<Product> all = List.of(hotel, surf, view);
        Set<Long> preferred = Set.of(hotel.getId(), surf.getId(), view.getId());
        List<Set<Long>> groups = List.of(Set.of(hotel.getId(), surf.getId()), Set.of(view.getId()));

        EngineResult byCoverage = engine.search(new EngineInput(DAY1, DAY2, 300_000, all, true, preferred, props.maxNodes(),
                null, List.of(), false, groups));
        EngineResult byRatio = engine.search(new EngineInput(DAY1, DAY2, 300_000, all, true, preferred, props.maxNodes()));

        assertThat(byCoverage.courses().get(0).products()).containsExactlyInAnyOrder(hotel, view);
        assertThat(byCoverage.courses().get(0).metrics().preferenceCoverage()).isEqualTo(1.0);
        assertThat(byCoverage.courses().get(1).products()).containsExactlyInAnyOrder(hotel, surf);
        assertThat(byCoverage.courses().get(1).metrics().preferenceCoverage()).isEqualTo(0.5);
        // 매물 비율만 보면 두 코스가 같은 점수다 (둘 다 선호 매물 100%)
        assertThat(byRatio.courses().get(0).score()).isEqualTo(byRatio.courses().get(1).score());
    }

    @Test
    void 숙소만_있는_코스가_1등이_되지_않는다() {
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product surf = activity(at(DAY2, 13, 0), at(DAY2, 15, 0), 40_000, 60_000);
        Product museum = activity(at(DAY2, 16, 0), at(DAY2, 18, 0), 20_000, 30_000);

        EngineResult result = search(DAY1, DAY2, 300_000, List.of(hotel, surf, museum));

        // 할인율이 같으면 숙소 + 체험 2개(상품 3개, 1박 + 낮 일정)가 1등
        assertThat(result.courses().get(0).products()).containsExactlyInAnyOrder(hotel, surf, museum);
        assertThat(result.courses().get(0).metrics().activityDays()).isEqualTo(1);
    }

    @Test
    void 버린_조합을_이유별로_센다() {
        Product hotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 100_000, 150_000);
        Product otherHotel = stay(at(DAY1, 15, 0), at(DAY2, 11, 0), 90_000, 120_000);
        Product a = activity(at(DAY1, 13, 0), at(DAY1, 15, 0), 30_000, 50_000);
        Product b = activity(at(DAY1, 14, 0), at(DAY1, 16, 0), 30_000, 50_000);
        Product pricey = activity(at(DAY2, 13, 0), at(DAY2, 15, 0), 180_000, 200_000);
        Product outside = activity(at(DAY2.plusDays(3), 13, 0), at(DAY2.plusDays(3), 15, 0), 10_000, 20_000);

        EngineStats stats = search(DAY1, DAY2, 200_000, List.of(hotel, otherHotel, a, b, pricey, outside)).stats();

        assertThat(stats.candidates()).isEqualTo(6);
        assertThat(stats.usable()).isEqualTo(5); // 여행 기간 밖의 매물은 처음부터 뺀다
        assertThat(stats.possibleCombinations()).isEqualTo(31); // 2^5 - 1
        assertThat(stats.rejected().get(PruneReason.SAME_NIGHT)).isPositive();
        assertThat(stats.rejected().get(PruneReason.TIME_OVERLAP)).isPositive();
        assertThat(stats.rejected().get(PruneReason.BUDGET)).isPositive();
        assertThat(stats.validCombinations() + stats.rejectedTotal()).isLessThan(31 * 5);
    }

    @Test
    void 기준일을_주면_사용일이_가까운_코스에_가산점을_준다() {
        CombinationEngine urgent = new CombinationEngine(props, new CourseScorer(props.score().withUrgency(0.1)));
        Product near = activity(at(DAY1, 13, 0), at(DAY1, 15, 0), 30_000, 50_000);
        Product far = activity(at(DAY1.plusDays(10), 13, 0), at(DAY1.plusDays(10), 15, 0), 30_000, 50_000);

        double nearScore = urgent.search(new EngineInput(DAY1, DAY1, 100_000, List.of(near), false, Set.of(), 1_000, DAY1.minusDays(1)))
                .courses().get(0).score();
        double farScore = urgent.search(new EngineInput(DAY1.plusDays(10), DAY1.plusDays(10), 100_000, List.of(far), false, Set.of(),
                1_000, DAY1.minusDays(1))).courses().get(0).score();
        double withoutToday = urgent.search(new EngineInput(DAY1, DAY1, 100_000, List.of(near), false, Set.of(), 1_000))
                .courses().get(0).score();

        // 하루 남으면 0.1 × (1 - 1/7), 7일 넘게 남으면 가산점 없음
        assertThat(nearScore - farScore).isCloseTo(0.1 * 6 / 7, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(withoutToday).isEqualTo(farScore);
    }

    @Test
    void 후보가_0개면_코스도_0개() {
        EngineResult result = search(DAY1, DAY2, 500_000, List.of());

        assertThat(result.courses()).isEmpty();
        assertThat(result.exploredNodes()).isZero();
    }

    @Test
    void 노드_상한에_걸리면_탐색을_끊는다() {
        List<Product> candidates = randomCandidates(30, new Random(1));

        EngineResult result = engine.search(new EngineInput(DAY1, DAY1.plusDays(2), 2_000_000, candidates, false, Set.of(), 500));

        assertThat(result.truncated()).isTrue();
        assertThat(result.exploredNodes()).isEqualTo(500);
        assertThat(result.courses()).isNotEmpty();
    }

    @Test
    void 후보_30개_성능() {
        List<Product> candidates = randomCandidates(30, new Random(42));
        search(DAY1, DAY1.plusDays(2), 1_000_000, candidates); // JIT 워밍업

        long started = System.nanoTime();
        EngineResult result = search(DAY1, DAY1.plusDays(2), 1_000_000, candidates);
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;

        System.out.printf("후보 30개, 2박 3일: %dms, 노드 %d, 상한 도달 %s%n", elapsedMs, result.exploredNodes(), result.truncated());
        assertThat(result.courses()).isNotEmpty();
        assertThat(elapsedMs).isLessThan(500); // 노션 11장 조합 엔진 목표 0.5초
    }

    /** 2박 3일 동안 강릉 근처에 흩어진 숙박 10개 + 체험 20개. */
    static List<Product> randomCandidates(int count, Random random) {
        List<Product> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            LocalDate day = DAY1.plusDays(random.nextInt(3));
            double lat = TestFixtures.LAT + (random.nextDouble() - 0.5) * 0.1;
            double lng = TestFixtures.LNG + (random.nextDouble() - 0.5) * 0.1;
            int origin = 50_000 + random.nextInt(150_000);
            int price = (int) (origin * (0.4 + random.nextDouble() * 0.5));
            if (i % 3 == 0) {
                LocalDate in = DAY1.plusDays(random.nextInt(2));
                list.add(product(ProductType.STAY, in.atTime(15, 0), in.plusDays(1).atTime(11, 0), price, origin, lat, lng));
            } else {
                int hour = 9 + random.nextInt(9);
                list.add(product(ProductType.EXPERIENCE, day.atTime(hour, 0), day.atTime(hour + 1 + random.nextInt(2), 0),
                        price / 3, origin / 3, lat, lng));
            }
        }
        return list;
    }
}
