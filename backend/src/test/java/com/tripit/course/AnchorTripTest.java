package com.tripit.course;

import static com.tripit.support.TestFixtures.activity;
import static com.tripit.support.TestFixtures.stay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripit.common.error.InvalidRequestException;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import com.tripit.course.product.Product;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 매물 하나를 중심으로 코스를 만들 때 조건을 그 매물에 맞추는 규칙.
 */
class AnchorTripTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);
    private static final LocalDate DAY2 = DAY1.plusDays(1);

    private static CourseConditions said(LocalDate start, LocalDate end, Integer people, Integer budget, String region) {
        return new CourseConditions(start, end, people, budget, region, List.of(ProductType.EXPERIENCE), List.of("야경"), 1);
    }

    @Test
    void 비운_지역과_날짜는_매물로_채우고_고정한다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 92_000, 160_000);

        CourseConditions c = AnchorTrip.conditions(said(null, null, 2, 200_000, null), null, hotel);

        assertThat(c.region()).isEqualTo("GANGNEUNG");
        assertThat(c.startDate()).isEqualTo(DAY1);
        assertThat(c.endDate()).isEqualTo(DAY2);
        assertThat(c.flexibleDays()).isZero();
        assertThat(c.fixedFields()).containsExactlyInAnyOrder("dates", "region");
        assertThat(c.productTypes()).contains(ProductType.EXPERIENCE, ProductType.STAY); // 숙박권만 빼고 고른 유형에 매물 유형을 더한다
        assertThat(c.preferences()).containsExactly("야경");
    }

    @Test
    void 체험은_당일이고_기간을_말하면_매물_날부터_그만큼() {
        Product show = activity(DAY1.atTime(19, 0), DAY1.atTime(21, 0), 20_000, 30_000);

        assertThat(AnchorTrip.conditions(said(null, null, 2, null, null), null, show).endDate()).isEqualTo(DAY1);
        assertThat(AnchorTrip.conditions(said(null, null, 2, null, null), 2, show).endDate()).isEqualTo(DAY1.plusDays(2));
    }

    @Test
    void 날짜_예산_인원_지역이_매물과_맞지_않으면_거절한다() {
        Product hotel = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 92_000, 160_000);

        assertThatThrownBy(() -> AnchorTrip.conditions(said(DAY2, DAY2.plusDays(1), 2, null, null), null, hotel))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("2026-12-26 ~ 2026-12-27");
        assertThatThrownBy(() -> AnchorTrip.conditions(said(null, null, 2, 50_000, null), null, hotel))
                .hasMessageContaining("92,000원");
        assertThatThrownBy(() -> AnchorTrip.conditions(said(null, null, 4, null, null), null, hotel))
                .hasMessageContaining("2명까지");
        assertThatThrownBy(() -> AnchorTrip.conditions(said(null, null, 2, null, "BUSAN"), null, hotel))
                .hasMessageContaining("지역");
    }
}
