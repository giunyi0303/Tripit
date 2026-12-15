package com.tripit.course.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.tripit.course.CourseProperties;
import org.junit.jupiter.api.Test;

/**
 * 노션 15장 "점수 계산 테스트" + 낮 일정 커버율, 구성 적정도.
 * 기본 가중치: 할인 0.30, 밤 0.20, 낮 0.20, 구성 0.15, 예산 여유 0.05, 선호 0.10 (합 1.0), 이동 감점 0.20.
 */
class CourseScorerTest {

    private final CourseScorer scorer = new CourseScorer(CourseProperties.Score.defaults());

    /** 1박 2일, 선호 없음, 이동 없음. */
    private static CourseMetrics oneNight(int price, int origin, int budget, int coveredNights, int activityDays, int items) {
        return new CourseMetrics(price, origin, budget, 1, coveredNights, 2, activityDays, items, 0, null);
    }

    /** 선호 항목(0.10)이 빠졌을 때의 재정규화: 가중합 / 0.90 * 1.0 */
    private static double withoutPreference(double weighted) {
        return weighted / 0.90;
    }

    @Test
    void 할인율_0퍼센트와_100퍼센트_경계() {
        // 숙박 1 + 체험 1(2일차), 상품 2개 → 밤 1.0, 낮 0.5, 구성 0.667
        double noDiscount = scorer.score(oneNight(100_000, 100_000, 200_000, 1, 1, 2));
        double fullDiscount = scorer.score(oneNight(0, 100_000, 200_000, 1, 1, 2));

        double common = 0.20 * 1.0 + 0.20 * 0.5 + 0.15 * (2.0 / 3);
        assertThat(noDiscount).isCloseTo(withoutPreference(0.30 * 0 + common + 0.05 * 0.5), within(1e-9));
        assertThat(fullDiscount).isCloseTo(withoutPreference(0.30 * 1 + common + 0.05 * 1.0), within(1e-9));
    }

    @Test
    void 원가가_0이면_할인율_0으로_본다() {
        CourseMetrics m = new CourseMetrics(0, 0, 100_000, 0, 0, 1, 1, 1, 0, null);

        // 당일 여행: 밤 커버율·선호 제외 → (0.30 + 0.20 + 0.15 + 0.05 = 0.70)으로 나눠 1.0으로 환산
        double weighted = 0.30 * 0 + 0.20 * 1.0 + 0.15 * (1.0 / 3) + 0.05 * 1.0;
        assertThat(scorer.score(m)).isCloseTo(weighted / 0.70, within(1e-9));
    }

    @Test
    void 당일_여행은_밤_커버율을_빼고_재정규화한다() {
        CourseMetrics m = new CourseMetrics(60_000, 100_000, 120_000, 0, 0, 1, 1, 2, 0, null);

        double weighted = 0.30 * 0.4 + 0.20 * 1.0 + 0.15 * (2.0 / 3) + 0.05 * 0.5;
        assertThat(scorer.score(m)).isCloseTo(weighted / 0.70, within(1e-9));
    }

    @Test
    void 모든_항목이_있으면_가중치를_그대로_쓴다() {
        // 2박 3일, 1밤 커버, 체험 있는 날 3일 중 1일, 상품 3개, 이동 90분/일
        CourseMetrics m = new CourseMetrics(50_000, 100_000, 100_000, 2, 1, 3, 1, 3, 90, 1.0);

        double expected = 0.30 * 0.5 + 0.20 * 0.5 + 0.20 * (1.0 / 3) + 0.15 * 1.0 + 0.05 * 0.5 + 0.10 * 1.0 - 0.20 * 0.5;
        assertThat(scorer.score(m)).isCloseTo(expected, within(1e-9));
    }

    @Test
    void 이동_부담은_최대_1로_자른다() {
        double threeHours = scorer.score(new CourseMetrics(50_000, 100_000, 100_000, 0, 0, 1, 1, 2, 180, null));
        double tenHours = scorer.score(new CourseMetrics(50_000, 100_000, 100_000, 0, 0, 1, 1, 2, 600, null));

        assertThat(tenHours).isCloseTo(threeHours, within(1e-9));
    }

    @Test
    void 숙소만_있는_코스보다_숙소와_체험이_있는_코스가_높다() {
        // 실제 MySQL 더미 데이터에서 숙소만 있는 코스가 1등이던 경우 (예산 30만, 1박 2일)
        double stayOnly = scorer.score(oneNight(109_000, 159_000, 300_000, 1, 0, 1));
        double stayAndActivity = scorer.score(oneNight(140_000, 210_000, 300_000, 1, 1, 2));
        double stayAndTwoActivities = scorer.score(oneNight(170_000, 260_000, 300_000, 1, 1, 3));

        assertThat(stayAndActivity).isGreaterThan(stayOnly);
        assertThat(stayAndTwoActivities).isGreaterThan(stayAndActivity);
    }

    @Test
    void 체험_할인이_아주_나쁘면_숙소만_코스가_이길_수도_있다() {
        // "무조건" 막는 규칙은 아니다: 할인 없는 비싼 체험(24만 원)이 예산을 거의 다 쓰면 숙소만 있는 코스가 낫다
        double stayOnly = scorer.score(oneNight(50_000, 150_000, 300_000, 1, 0, 1));
        double withFullPriceActivity = scorer.score(oneNight(290_000, 390_000, 300_000, 1, 1, 2));

        assertThat(stayOnly).isGreaterThan(withFullPriceActivity);
    }

    @Test
    void 상품_3개일_때_구성_적정도가_가장_높다() {
        assertThat(scorer.itemFit(3)).isEqualTo(1.0);
        assertThat(scorer.itemFit(2)).isCloseTo(2.0 / 3, within(1e-9));
        assertThat(scorer.itemFit(4)).isCloseTo(2.0 / 3, within(1e-9));
        assertThat(scorer.itemFit(1)).isCloseTo(1.0 / 3, within(1e-9));
        assertThat(scorer.itemFit(6)).isZero();

        // 다른 조건이 같으면 3개짜리가 2개, 4개짜리보다 높다 (2박 3일, 낮 커버 2/3)
        double two = scorer.score(new CourseMetrics(200_000, 300_000, 500_000, 2, 2, 3, 2, 2, 0, null));
        double three = scorer.score(new CourseMetrics(200_000, 300_000, 500_000, 2, 2, 3, 2, 3, 0, null));
        double four = scorer.score(new CourseMetrics(200_000, 300_000, 500_000, 2, 2, 3, 2, 4, 0, null));
        assertThat(three).isGreaterThan(two).isGreaterThan(0);
        assertThat(three).isGreaterThan(four);
    }

    @Test
    void 선호_점수는_매물_비율과_취향_충족률을_섞는다() {
        CourseMetrics half = new CourseMetrics(100_000, 100_000, 200_000, 1, 1, 2, 1, 2, 0, 1.0, null, 0.5);
        CourseMetrics unknown = new CourseMetrics(100_000, 100_000, 200_000, 1, 1, 2, 1, 2, 0, 1.0, null, null);

        assertThat(scorer.preferenceFit(half)).isCloseTo(0.3 * 1.0 + 0.7 * 0.5, within(1e-9));
        assertThat(scorer.preferenceFit(unknown)).isEqualTo(1.0); // 충족률을 모르면 매물 비율만
        assertThat(new CourseScorer(CourseProperties.Score.defaults().withPreferenceCoverage(0)).preferenceFit(half))
                .isEqualTo(1.0);
    }

    @Test
    void 여행_스타일마다_양의_가중치_합은_1이다() {
        for (String style : java.util.List.of("VALUE", "REST", "ACTIVE")) {
            CourseProperties.Score w = CourseProperties.Score.defaults().forStyle(style);
            assertThat(w.discount() + w.nightCoverage() + w.dayCoverage() + w.itemCount() + w.budgetSlack() + w.preference())
                    .as(style).isCloseTo(1.0, within(1e-9));
        }
    }

    @Test
    void 휴양형은_숙소_있고_이동_적은_코스를_가성비형과_액티비티형은_싸고_체험_많은_코스를_고른다() {
        // A: 숙소 없이 체험으로 이틀을 채운 싼 코스, 하루 이동 60분
        CourseMetrics cheapActive = new CourseMetrics(60_000, 150_000, 300_000, 1, 0, 2, 2, 3, 60, null);
        // B: 숙소가 있고 체험은 하루, 덜 싸고 하루 이동 10분
        CourseMetrics restful = new CourseMetrics(150_000, 200_000, 300_000, 1, 1, 2, 1, 2, 10, null);
        CourseProperties.Score base = CourseProperties.Score.defaults();
        CourseScorer value = new CourseScorer(base.forStyle("VALUE"));
        CourseScorer rest = new CourseScorer(base.forStyle("REST"));
        CourseScorer active = new CourseScorer(base.forStyle("ACTIVE"));

        assertThat(rest.score(restful)).isGreaterThan(rest.score(cheapActive));
        assertThat(value.score(cheapActive)).isGreaterThan(value.score(restful));
        assertThat(active.score(cheapActive)).isGreaterThan(active.score(restful));
        assertThat(rest.score(restful) - rest.score(cheapActive))
                .isGreaterThan(scorer.score(restful) - scorer.score(cheapActive));
    }
}
