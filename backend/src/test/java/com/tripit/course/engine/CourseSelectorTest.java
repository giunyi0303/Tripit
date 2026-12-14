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

    @Test
    void 후보가_부족하면_있는_만큼만() {
        assertThat(selector.select(List.of(course(0.5, 1)), 3)).hasSize(1);
        assertThat(selector.select(List.of(), 3)).isEmpty();
    }
}
