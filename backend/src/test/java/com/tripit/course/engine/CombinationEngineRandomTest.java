package com.tripit.course.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.tripit.condition.ProductType;
import com.tripit.course.CourseProperties;
import com.tripit.course.product.Product;
import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 무작위 매물로 조합 규칙이 항상 지켜지는지 확인한다.
 * 규칙은 엔진 코드를 쓰지 않고 여기에서 다시 계산한다.
 */
class CombinationEngineRandomTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);

    private final CourseProperties props = CourseProperties.defaults();
    private final CombinationEngine engine = new CombinationEngine(props, new CourseScorer(props.score()));

    private record Case(LocalDate end, int budget, List<Product> candidates) {
    }

    private static Case randomCase(Random random, int maxProducts) {
        int nights = random.nextInt(4);
        List<Product> products = new ArrayList<>();
        for (int i = random.nextInt(maxProducts + 1); i > 0; i--) {
            double lat = 37.75 + (random.nextDouble() - 0.5) * 0.5;
            double lng = 128.88 + (random.nextDouble() - 0.5) * 0.5;
            LocalDate date = DAY1.plusDays(random.nextInt(nights + 3) - 1); // 여행 기간 앞뒤 하루도 섞는다
            int price = (1 + random.nextInt(20)) * 10_000;
            boolean stay = random.nextInt(3) == 0;
            LocalDateTime start = stay ? date.atTime(15, 0) : date.atTime(9 + random.nextInt(11), 30 * random.nextInt(2));
            LocalDateTime end = stay ? date.plusDays(1 + random.nextInt(2)).atTime(11, 0) : start.plusHours(1 + random.nextInt(4));
            products.add(TestFixtures.product(stay ? ProductType.STAY : ProductType.EXPERIENCE, start, end, price,
                    (int) (price * (1 + random.nextDouble())), lat, lng));
        }
        return new Case(DAY1.plusDays(nights), (5 + random.nextInt(60)) * 10_000, products);
    }

    private EngineInput input(Case c) {
        return new EngineInput(DAY1, c.end(), c.budget(), c.candidates(), false, Set.of(), props.maxNodes());
    }

    private void assertRules(Case c, List<Product> products) {
        assertThat(products).isNotEmpty().doesNotHaveDuplicates();
        assertThat(products.stream().mapToLong(Product::getTransferPrice).sum()).isLessThanOrEqualTo(c.budget());

        Set<LocalDate> nights = new HashSet<>();
        for (Product p : products) {
            assertThat(p.getStartAt().toLocalDate()).isAfterOrEqualTo(DAY1);
            assertThat(p.getEndAt()).isBeforeOrEqualTo(c.end().plusDays(1).atStartOfDay());
            if (p.getType().isStay()) {
                for (LocalDate d = p.getStartAt().toLocalDate(); d.isBefore(p.getEndAt().toLocalDate()); d = d.plusDays(1)) {
                    assertThat(nights.add(d)).as("같은 밤에 숙박 두 개: %s", d).isTrue();
                }
            }
        }
        List<Product> activities = products.stream().filter(p -> !p.getType().isStay()).toList();
        for (LocalDate d = DAY1; !d.isAfter(c.end()); d = d.plusDays(1)) {
            LocalDate day = d;
            assertThat(activities.stream().filter(a -> a.getStartAt().toLocalDate().equals(day)).count())
                    .isLessThanOrEqualTo(props.maxActivitiesPerDay());
        }
        for (Product stay : products.stream().filter(p -> p.getType().isStay()).toList()) {
            for (Product a : activities) {
                assertThat(a.getStartAt().isBefore(stay.getStartAt().plusMinutes(30)) && a.getEndAt().isAfter(stay.getStartAt()))
                        .as("체크인 시각과 겹침: %s, %s", stay, a).isFalse();
                for (LocalDate d = stay.getStartAt().toLocalDate(); d.isBefore(stay.getEndAt().toLocalDate()); d = d.plusDays(1)) {
                    assertThat(a.getStartAt().isBefore(d.plusDays(1).atTime(11, 0)) && a.getEndAt().isAfter(d.atTime(22, 0)))
                            .as("밤 시간과 겹침: %s, %s", stay, a).isFalse();
                }
            }
        }
        for (int i = 0; i < activities.size(); i++) {
            for (int j = i + 1; j < activities.size(); j++) {
                Product a = activities.get(i);
                Product b = activities.get(j);
                assertThat(a.getStartAt().isBefore(b.getEndAt()) && b.getStartAt().isBefore(a.getEndAt()))
                        .as("시간이 겹침: %s, %s", a, b).isFalse();
            }
        }
    }

    @Test
    void 어떤_매물이_와도_예산_날짜_시간_숙박_규칙을_지킨다() {
        Random random = new Random(7);
        int made = 0;
        for (int i = 0; i < 500; i++) {
            Case c = randomCase(random, 12);
            for (CourseCandidate course : engine.search(input(c)).courses()) {
                assertRules(c, course.products());
                assertThat(course.metrics().totalPrice())
                        .isEqualTo(course.products().stream().mapToInt(Product::getTransferPrice).sum());
                made++;
            }
            CourseCandidate greedy = engine.greedyCheapest(input(c));
            if (greedy != null) {
                assertRules(c, greedy.products());
            }
        }
        assertThat(made).isGreaterThan(1000);
    }

    /** 매물을 넣는 순서를 바꿔 모든 조합을 만들어도 엔진의 1등보다 점수가 높은 조합이 없어야 한다. */
    @Test
    void 엔진의_1등은_가능한_모든_조합_중_점수가_가장_높다() {
        Random random = new Random(11);
        for (int i = 0; i < 100; i++) {
            Case c = randomCase(random, 8);
            List<CourseCandidate> found = engine.search(input(c)).courses();
            double best = 0;
            for (int mask = 1; mask < 1 << c.candidates().size(); mask++) {
                List<Product> subset = new ArrayList<>();
                for (int k = 0; k < c.candidates().size(); k++) {
                    if ((mask & 1 << k) != 0) {
                        subset.add(c.candidates().get(k));
                    }
                }
                // 부분집합만 후보로 주고, 전부 담긴 코스가 나오면 가능한 조합이다
                Case only = new Case(c.end(), c.budget(), subset);
                best = Math.max(best, engine.search(input(only)).courses().stream()
                        .filter(course -> course.products().size() == subset.size())
                        .mapToDouble(CourseCandidate::score).max().orElse(0));
            }
            assertThat(found.isEmpty() ? 0 : found.get(0).score()).isCloseTo(best, within(1e-9));
        }
    }

    @Test
    void 예산과_가격이_int_최댓값에_가까워도_합계가_넘치지_않는다() {
        Product a = TestFixtures.activity(DAY1.atTime(10, 0), DAY1.atTime(11, 0), 1_500_000_000, 1_600_000_000);
        Product b = TestFixtures.activity(DAY1.atTime(13, 0), DAY1.atTime(14, 0), 1_500_000_000, 1_600_000_000);
        Case c = new Case(DAY1, 2_000_000_000, List.of(a, b));

        assertThat(engine.search(input(c)).courses()).allSatisfy(course -> assertRules(c, course.products()));
    }
}
