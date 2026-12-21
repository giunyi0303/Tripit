package com.tripit.ai.reason;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 노션 8장 "추천 이유 환각 검증": 문장 속 가격·날짜·상품명을 실제 코스 데이터와 대조.
 */
class ReasonFactCheckerTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);

    /** 강릉 1박 2일, 2명, 예산 30만 원. 호텔 109,000원(원가 159,000원) + 도자기 공방 31,000원(원가 51,000원) */
    static final CourseFacts FACTS = new CourseFacts(1, "GANGNEUNG", "강릉", DAY1, DAY1.plusDays(1), 1, 2, 2, 300_000,
            140_000, 210_000, 70_000, 33, List.of("바다"),
            List.of(new CourseFacts.Item("강릉 오션뷰 호텔(더미)", "숙박", DAY1, "15:00", 109_000, 159_000, 31),
                    new CourseFacts.Item("강릉 도자기 공방(더미)", "체험", DAY1.plusDays(1), "15:30", 31_000, 51_000, 39)),
            List.of(new CourseFacts.Spot("초당 순두부", "음식점")));

    private final ReasonFactChecker checker = new ReasonFactChecker(TestFixtures.REGIONS, ReasonProperties.defaults());

    private ReasonFactChecker.Result check(String text) {
        return checker.check(text, FACTS);
    }

    @Test
    void 코스_데이터와_맞는_문장은_통과() {
        ReasonFactChecker.Result result = check(
                "「강릉 오션뷰 호텔」과 「강릉 도자기 공방」을 140,000원에 담은 강릉 1박 2일 코스예요. "
                        + "원가보다 7만 원(33%) 저렴하고 12월 27일 오후 체험까지 즐길 수 있어요.");

        assertThat(result.passed()).as(result.summary()).isTrue();
    }

    @Test
    void 템플릿_문장은_항상_통과() {
        assertThat(check(ReasonTemplate.render(FACTS)).passed()).isTrue();
    }

    @Test
    void 반올림한_금액_표현도_같은_단위로_비교한다() {
        assertThat(check("원가보다 약 7만 원 저렴해요. 1인당 7만 원이에요.").passed()).isTrue();
        assertThat(check("호텔이 11만 원이에요.").passed()).isTrue();      // 109,000 → 11만
        assertThat(check("호텔이 10만 9천 원이에요.").passed()).isTrue();
    }

    @Test
    void 총액과_1인당_옆의_금액은_그_값이어야_한다() {
        assertThat(check("총 14만 원, 1인당 7만 원이에요.").passed()).isTrue();
        assertThat(check("원가보다 총 7만 원 저렴해요.").passed()).isTrue();
        // 둘 다 코스에 있는 금액이지만 자리가 바뀌었다
        assertThat(check("총 7만 원으로 다녀올 수 있어요.").mismatches()).containsExactly("총액 70,000원");
        assertThat(check("1인당 14만 원이에요.").mismatches()).containsExactly("1인당 금액 140,000원");
    }

    @Test
    void 코스에_없는_선호를_있는_것처럼_쓰면_불일치() {
        CourseFacts facts = new CourseFacts(1, "GANGNEUNG", "강릉", DAY1, DAY1.plusDays(1), 1, 2, 2, 300_000,
                140_000, 210_000, 70_000, 33, List.of("바다"), FACTS.items(), FACTS.fillers(), List.of("야경", "산"));

        assertThat(checker.check("바다와 야경을 함께 즐길 수 있어요.", facts).mismatches()).containsExactly("코스에 없는 선호 야경");
        assertThat(checker.check("야경은 없지만 바다를 볼 수 있어요.", facts).passed()).isTrue();
        assertThat(checker.check("예산 안에서 산책하기 좋아요.", facts).passed()).isTrue();
    }

    @Test
    void 없는_금액은_불일치() {
        ReasonFactChecker.Result result = check("원가보다 80,000원 저렴해요.");

        assertThat(result.mismatches()).containsExactly("금액 80,000원");
        assertThat(result.summary()).startsWith("FACT_MISMATCH");
    }

    @Test
    void 할인율을_예산과_비교하면_불일치() {
        assertThat(check("총예산 대비 33% 할인된 가격이에요.").mismatches()).containsExactly("예산 대비 할인율");
        assertThat(check("예산 300,000원 대비 33% 할인 혜택이 있어요.").mismatches()).containsExactly("예산 대비 할인율");
        assertThat(check("예산 안에서 원가 대비 33% 할인된 가격이에요.").passed()).isTrue();
    }

    @Test
    void 할인이_없으면_할인을_말하지_않는다() {
        CourseFacts facts = new CourseFacts(1, "GANGNEUNG", "강릉", DAY1, DAY1, 0, 1, 2, 300_000, 31_000, 31_000, 0, 0, List.of(),
                List.of(new CourseFacts.Item("강릉 도자기 공방", "체험", DAY1, "15:30", 31_000, 31_000, 0)), List.of());

        assertThat(ReasonTemplate.render(facts)).doesNotContain("%").doesNotContain("저렴");
        assertThat(checker.check(ReasonTemplate.render(facts), facts).passed()).isTrue();
        assertThat(checker.check("원가 대비 0% 할인된 코스예요.", facts).mismatches()).containsExactly("할인율 0%");
        assertThat(checker.check("원가보다 0원 저렴해요.", facts).mismatches()).containsExactly("금액 0원");
    }

    @Test
    void 너무_큰_숫자도_예외가_아니라_불일치다() {
        for (String text : List.of("99999999999999999999원이에요.", "99999999999999999999만 원이에요.", "99999999999999999999천 원이에요.",
                "99999999999명이 가요.", "99999999999박 코스예요.", "1박 99999999999일 코스예요.", "99999999999999999999%예요.")) {
            assertThat(check(text).mismatches()).as(text).isNotEmpty();
        }
    }

    @Test
    void 틀린_할인율_날짜_기간_인원은_불일치() {
        assertThat(check("50% 할인된 코스예요.").mismatches()).containsExactly("할인율 50%");
        assertThat(check("12월 29일에 출발해요.").mismatches()).containsExactly("날짜 12월 29일");
        assertThat(check("2박 3일 코스예요.").mismatches()).containsExactly("기간 2박 3일");
        assertThat(check("당일 코스예요.").mismatches()).containsExactly("기간 당일");
        assertThat(check("4명이 즐기기 좋아요.").mismatches()).containsExactly("인원 4명");
    }

    @Test
    void 코스에_없는_상품명이나_다른_지역은_불일치() {
        assertThat(check("「속초 요트 투어」도 들어 있어요.").mismatches()).containsExactly("상품명 「속초 요트 투어」");
        assertThat(check("부산 바다를 보며 쉴 수 있어요.").mismatches()).containsExactly("지역 부산");
        assertThat(check("「초당 순두부」에서 점심을 드세요.").passed()).isTrue(); // 채운 장소 이름은 허용
    }

    @Test
    void 상품명_안의_숫자와_지역명은_대조하지_않는다() {
        CourseFacts facts = new CourseFacts(1, "GANGNEUNG", "강릉", DAY1, DAY1.plusDays(1), 1, 2, 2, 300_000,
                140_000, 210_000, 70_000, 33, List.of(),
                List.of(new CourseFacts.Item("부산식 2인 바베큐 3시간 체험", "체험", DAY1, "15:00", 140_000, 210_000, 33)),
                List.of());

        assertThat(checker.check("「부산식 2인 바베큐 3시간 체험」이 포함됐어요.", facts).passed()).isTrue();
    }

    @Test
    void 세_문장_이상이거나_너무_길면_형식_위반() {
        ReasonFactChecker.Result result = check("좋아요. 정말 좋아요. 꼭 가 보세요.");

        assertThat(result.formatErrors()).containsExactly("문장 3개 > 2개");
        assertThat(result.summary()).startsWith("FORMAT_INVALID");
        assertThat(check("가".repeat(201)).formatErrors()).containsExactly("길이 201자 > 200자");
        assertThat(check(" ").formatErrors()).containsExactly("빈 문장");
    }
}
