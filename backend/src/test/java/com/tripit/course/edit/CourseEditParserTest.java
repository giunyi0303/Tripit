package com.tripit.course.edit;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.condition.ProductType;
import com.tripit.support.TestFixtures;
import org.junit.jupiter.api.Test;

class CourseEditParserTest {

    private final CourseEditParser parser = new CourseEditParser(TestFixtures.PREFERENCE_TAGS);

    @Test
    void 코스_번호와_매물_유형과_더_싸게를_읽는다() {
        CourseEdit edit = parser.parse("2번 코스에서 숙소만 더 싼 걸로");
        assertThat(edit.rank()).isEqualTo(2);
        assertThat(edit.target()).isEqualTo(ProductType.STAY);
        assertThat(edit.cheaper()).isTrue();

        assertThat(parser.parse("두 번째 코스 호텔 좀 저렴하게").rank()).isEqualTo(2);
        assertThat(parser.parse("세번째 추천 숙박 가격 낮춰줘").rank()).isEqualTo(3);
    }

    @Test
    void 취향은_원하는_것과_피할_것으로_나눈다() {
        CourseEdit indoor = parser.parse("체험은 실내로 바꿔줘");
        assertThat(indoor.rank()).isNull();
        assertThat(indoor.target()).isEqualTo(ProductType.EXPERIENCE);
        assertThat(indoor.wanted()).containsExactly("실내");
        assertThat(indoor.cheaper()).isFalse();

        CourseEdit noSea = parser.parse("바다 말고 다른 걸로");
        assertThat(noSea.unwanted()).containsExactly("바다");
        assertThat(noSea.wanted()).isEmpty();
    }

    @Test
    void 무엇을_바꿀지_없으면_알아듣지_못한_것이다() {
        assertThat(parser.parse("고마워").understood()).isFalse();
        assertThat(parser.parse("2번 코스 좋네").understood()).isFalse();
    }

    @Test
    void 바꾼_매물_이름에_맞춰_로와_으로를_붙인다() {
        assertThat(CourseEditService.ro("강릉 주문진 바다 펜션 1박")).isEqualTo("으로");
        assertThat(CourseEditService.ro("부산 해운대 레지던스")).isEqualTo("로");
        assertThat(CourseEditService.ro("아쿠아리움 입장권 3")).isEqualTo("으로");
        assertThat(CourseEditService.ro("요트 투어 2")).isEqualTo("로");
        assertThat(CourseEditService.ro("호텔 1")).isEqualTo("로");
    }
}
