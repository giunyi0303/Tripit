package com.tripit.course.tag;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.support.TestFixtures;
import org.junit.jupiter.api.Test;

/** 시연용 매물 제목으로 규칙 태그를 확인한다. */
class ProductTagRulesTest {

    private final ProductTagRules rules = new ProductTagRules(TestFixtures.OBJECT_MAPPER);

    @Test
    void 제목만으로_알_수_없던_취향을_태그로_붙인다() {
        assertThat(rules.tagsOf("부산 해운대 아쿠아리움 입장권 3인")).containsExactly("실내", "아이랑", "아쿠아리움");
        assertThat(rules.tagsOf("강릉 경포 서핑 강습 2인")).containsExactly("바다", "서핑");
        assertThat(rules.tagsOf("강릉 대관령 숲길 트레킹 가이드 3인")).containsExactly("산", "트레킹");
        assertThat(rules.tagsOf("강릉 경포 온천 스파 이용권 2인")).containsExactly("온천", "힐링", "실내");
        assertThat(rules.tagsOf("강릉 연곡 솔숲 글램핑 1박")).containsExactly("캠핑", "힐링");
        assertThat(rules.tagsOf("제주 애월 감귤 따기 체험 3인")).containsExactly("아이랑", "감귤 따기");
        assertThat(rules.tagsOf("강릉 오죽헌 한옥 다도 체험 2인")).containsExactly("힐링", "역사", "다도");
    }

    @Test
    void 지명에_든_글자로_잘못_붙이지_않는다() {
        // "부산", "용두산"의 산은 등산이 아니다
        assertThat(rules.tagsOf("부산역 비즈니스 호텔 1박")).isEmpty();
        assertThat(rules.tagsOf("부산 용두산 야경 전망대 입장권 2인")).containsExactly("야경");
        assertThat(rules.tagsOf("")).isEmpty();
        assertThat(rules.tagsOf(null)).isEmpty();
    }
}
