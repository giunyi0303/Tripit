package com.tripit.course.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.course.product.Product;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CourseSelectorTest {

    private final CourseSelector selector = new CourseSelector(0.30);
    private static final LocalDate DAY = LocalDate.of(2026, 12, 26);

    private static CourseCandidate course(double score, long... productIds) {
        List<Product> products = Arrays.stream(productIds)
                .mapToObj(id -> Product.builder().id(id).build())
                .toList();
        return new CourseCandidate(DAY, DAY, products, null, score);
    }

    @Test
    void 다양성_감점으로_순위가_바뀐다() {
        CourseCandidate best = course(0.80, 1, 2);
        CourseCandidate similar = course(0.78, 1, 2, 3);   // 2/3 겹침 → 0.78 - 0.20 = 0.58
        CourseCandidate different = course(0.60, 4, 5);    // 겹침 없음 → 0.60

        List<CourseSelector.Selected> selected = selector.select(List.of(best, similar, different), 3);

        assertThat(selected).extracting(CourseSelector.Selected::course).containsExactly(best, different, similar);
        assertThat(selected.get(2).finalScore()).isCloseTo(0.58, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void 상품_구성이_같은_코스는_한_번만_고른다() {
        CourseCandidate a = course(0.80, 1, 2);
        CourseCandidate sameProducts = course(0.79, 2, 1);

        assertThat(selector.select(List.of(a, sameProducts), 3)).hasSize(1);
    }

    private static CourseCandidate priced(double score, int price, double travelMinutes, long... productIds) {
        List<Product> products = Arrays.stream(productIds).mapToObj(id -> Product.builder().id(id).build()).toList();
        CourseMetrics metrics = new CourseMetrics(price, price * 2, 300_000, 1, 1, 2, 1, productIds.length, travelMinutes, null);
        return new CourseCandidate(DAY, DAY, products, metrics, score);
    }

    @Test
    void 자리마다_목적에_가장_맞는_코스를_고른다() {
        CourseCandidate best = priced(0.80, 200_000, 30, 1, 2);
        CourseCandidate cheap = priced(0.75, 90_000, 40, 3, 4);
        CourseCandidate close = priced(0.72, 180_000, 5, 5, 6);
        CourseCandidate cheapest = priced(0.40, 50_000, 0, 7);   // 점수가 1위의 85%보다 낮아 어느 목적으로도 고르지 않는다

        List<CourseSelector.Selected> selected = selector.select(List.of(best, cheap, close, cheapest), 3,
                List.of(CoursePurpose.BEST, CoursePurpose.VALUE, CoursePurpose.CLOSE));

        assertThat(selected).extracting(CourseSelector.Selected::course).containsExactly(best, cheap, close);
        assertThat(selected).extracting(CourseSelector.Selected::purpose)
                .containsExactly(CoursePurpose.BEST, CoursePurpose.VALUE, CoursePurpose.CLOSE);
        // 목적 없이 고르면 점수순
        assertThat(selector.select(List.of(best, close, cheap), 3)).extracting(CourseSelector.Selected::purpose)
                .containsOnlyNulls();
    }

    @Test
    void 고른_코스_안에서_목적에_더_맞는_코스에_그_이름을_붙인다() {
        // 점수 1위가 가장 싸기도 하다. 그대로 두면 2번째로 고른 더 비싼 코스가 "가성비 코스"가 된다
        CourseCandidate cheapBest = priced(0.80, 90_000, 30, 1, 2);
        CourseCandidate pricey = priced(0.78, 200_000, 10, 3, 4);

        List<CourseSelector.Selected> selected = selector.select(List.of(cheapBest, pricey), 2,
                List.of(CoursePurpose.CLOSE, CoursePurpose.VALUE));

        assertThat(selected).extracting(CourseSelector.Selected::course).containsExactly(pricey, cheapBest);
        assertThat(selected).extracting(CourseSelector.Selected::purpose).containsExactly(CoursePurpose.CLOSE, CoursePurpose.VALUE);
    }

    @Test
    void 여행_스타일과_선호에_따라_목적을_정한다() {
        assertThat(CoursePurpose.forRequest(null, false))
                .containsExactly(CoursePurpose.BEST, CoursePurpose.VALUE, CoursePurpose.CLOSE);
        assertThat(CoursePurpose.forRequest("REST", true))
                .containsExactly(CoursePurpose.TASTE, CoursePurpose.RELAXED, CoursePurpose.CLOSE);
        assertThat(CoursePurpose.forRequest("VALUE", false))
                .containsExactly(CoursePurpose.VALUE, CoursePurpose.URGENT, CoursePurpose.BEST);
        assertThat(CoursePurpose.forRequest("ACTIVE", true))
                .containsExactly(CoursePurpose.FULL, CoursePurpose.TASTE, CoursePurpose.VALUE);
    }

    @Test
    void 후보가_부족하면_있는_만큼만() {
        assertThat(selector.select(List.of(course(0.5, 1)), 3)).hasSize(1);
        assertThat(selector.select(List.of(), 3)).isEmpty();
    }
}
