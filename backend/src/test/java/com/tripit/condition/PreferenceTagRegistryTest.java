package com.tripit.condition;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.support.TestFixtures;
import org.junit.jupiter.api.Test;

class PreferenceTagRegistryTest {

    private final PreferenceTagRegistry tags = TestFixtures.PREFERENCE_TAGS;

    @Test
    void 산_선호는_부산이나_산책을_등산으로_보지_않는다() {
        for (String title : new String[]{"부산 서면 시티 호텔 1박", "강릉 선교장 한복 역사 산책", "제주 해산물 미식 체험"}) {
            assertThat(tags.matches("산", title)).as(title).isFalse();
            assertThat(tags.findTags(title)).as(title).doesNotContain("산");
        }
        assertThat(tags.matches("산", "강릉 대관령 숲길 트레킹 가이드")).isTrue();
        assertThat(tags.matches("산", "제주 한라산 숲길 탐방")).isTrue();
    }

    @Test
    void 태그_글자나_키워드가_있으면_맞는_매물이다() {
        assertThat(tags.matches("바다", "강릉 경포 오션뷰 호텔")).isTrue();
        assertThat(tags.matches("온천", "부산 해운대 스파 이용권")).isTrue();
        assertThat(tags.matches("온천", "제주 중문 서핑 강습")).isFalse();
        assertThat(tags.matches("카페", null)).isFalse();
    }
}
