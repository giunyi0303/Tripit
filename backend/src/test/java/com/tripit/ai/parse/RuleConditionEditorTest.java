package com.tripit.ai.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class RuleConditionEditorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private static final CourseConditions PREVIOUS = new CourseConditions(LocalDate.of(2026, 12, 26),
            LocalDate.of(2026, 12, 28), 2, 300_000, "GANGNEUNG", List.of(ProductType.STAY), List.of("바다"), 1);

    private final RuleConditionEditor editor = TestFixtures.RULE_EDITOR;

    private CourseConditions edit(String sentence) {
        return editor.edit(sentence, TODAY, PREVIOUS);
    }

    @Test
    void 말한_필드만_바꾸고_나머지는_그대로_둔다() {
        assertThat(edit("아 예산은 40만으로 해줘")).isEqualTo(PREVIOUS.withBudget(400_000));
        assertThat(edit("고마워")).isEqualTo(PREVIOUS);
    }

    @Test
    void 희망사항은_이어받고_새로_말한_것만_더한다() {
        CourseConditions disliked = edit("바다는 질렸어, 여유롭게");
        assertThat(disliked.avoid()).containsExactly("바다");
        assertThat(disliked.preferences()).doesNotContain("바다");
        assertThat(disliked.pace()).isEqualTo("RELAXED");

        CourseConditions next = editor.edit("예산은 40만으로", TODAY, disliked);
        assertThat(next.avoid()).containsExactly("바다");
        assertThat(next.pace()).isEqualTo("RELAXED");
        assertThat(next.budget()).isEqualTo(400_000);

        assertThat(editor.edit("역시 바다 보고 싶어", TODAY, disliked).avoid()).isEmpty();
    }

    @Test
    void 꼭_할_활동과_숙소_조건도_이어받는다() {
        // 숙박권만 찾는 조건에는 꼭 할 활동을 넣을 수 없다
        assertThat(edit("서핑은 꼭 하고 싶어").requiredActivities()).isEmpty();

        CourseConditions any = new CourseConditions(LocalDate.of(2026, 12, 26), LocalDate.of(2026, 12, 28), 2, 300_000,
                "GANGNEUNG", List.of(), List.of("바다"), 0);
        CourseConditions must = editor.edit("서핑은 꼭 하고 싶고 숙소는 무조건 있어야 해", TODAY, any);
        assertThat(must.requiredActivities()).containsExactly("서핑");
        assertThat(must.stayPolicy()).isEqualTo(CourseConditions.ALL_NIGHTS);

        CourseConditions next = editor.edit("예산은 40만으로", TODAY, must);
        assertThat(next.requiredActivities()).containsExactly("서핑");
        assertThat(next.stayPolicy()).isEqualTo(CourseConditions.ALL_NIGHTS);

        CourseConditions dropped = editor.edit("서핑은 별로야, 숙소는 이미 예약했어", TODAY, must);
        assertThat(dropped.requiredActivities()).isEmpty();
        assertThat(dropped.avoid()).containsExactly("서핑");
        assertThat(dropped.stayPolicy()).isNull();
        assertThat(dropped.productTypes()).doesNotContain(com.tripit.condition.ProductType.STAY);
    }

    @Test
    void 바꾸지_말라고_한_필드와_버릴_값을_구분한다() {
        assertThat(edit("예산 말고 날짜만 1월 2일로 바꿔줘"))
                .isEqualTo(PREVIOUS.withDates(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 4)));
        assertThat(edit("30만 원 말고 25만 원").budget()).isEqualTo(250_000);
        assertThat(edit("강릉 말고 부산으로").region()).isEqualTo("BUSAN");
        assertThat(edit("강릉 말고 다른 데").region()).isNull();
    }

    @Test
    void 이전_값에_더하거나_뺀다() {
        assertThat(edit("하루 더 있을래").endDate()).isEqualTo("2026-12-29");
        assertThat(edit("1박 줄여줘").endDate()).isEqualTo("2026-12-27");
        assertThat(edit("일주일 미뤄줘").startDate()).isEqualTo("2027-01-02");
        assertThat(edit("일주일 미뤄줘").endDate()).isEqualTo("2027-01-04");
        assertThat(edit("한 명 더 가기로 했어").people()).isEqualTo(3);
        assertThat(edit("10만원 더 쓸 수 있어").budget()).isEqualTo(400_000);
        assertThat(edit("5만원만 줄여줘").budget()).isEqualTo(250_000);
        assertThat(edit("20만원으로 줄여줘").budget()).isEqualTo(200_000);
    }

    @Test
    void 인당과_박당은_이전_인원과_기간으로_계산한다() {
        assertThat(edit("인당 20만원").budget()).isEqualTo(400_000);
        assertThat(edit("3명이고 인당 20만원").budget()).isEqualTo(600_000);
        assertThat(edit("1박당 10만원").budget()).isEqualTo(200_000);
    }

    @Test
    void 취향과_상품_유형은_더하거나_뺀다() {
        assertThat(edit("카페도 가고 싶어").preferences()).containsExactly("바다", "카페");
        assertThat(edit("바다 말고 온천").preferences()).containsExactly("온천");
        assertThat(edit("체험도 보여줘").productTypes()).containsExactlyInAnyOrder(ProductType.STAY, ProductType.EXPERIENCE);
        assertThat(edit("체험도 입장권도 보여줘").productTypes()).isEmpty();
    }

    @Test
    void 새_값_없이_바꾸겠다고만_하면_비워서_다시_묻는다() {
        assertThat(edit("날짜 바꿀래").missingFields()).containsExactly("startDate", "endDate");
        assertThat(edit("날짜 바꿀래").budget()).isEqualTo(300_000);
        assertThat(edit("지역은 어디든 좋아").region()).isNull();
    }

    @Test
    void 처음부터_다시라고_하면_이전_조건을_버린다() {
        CourseConditions result = edit("처음부터 다시 할게 1월 9일 당일치기 혼자");

        assertThat(result.people()).isEqualTo(1);
        assertThat(result.budget()).isNull();
        assertThat(result.preferences()).isEmpty();
    }

    @Test
    void 허용_범위를_벗어나면_그_필드만_비운다() {
        assertThat(edit("15명으로 바꿔줘").people()).isNull();
        assertThat(edit("3명 빠졌어").people()).isNull();
        assertThat(edit("20박으로 늘려줘").startDate()).isEqualTo("2026-12-26");
        assertThat(edit("20박으로 늘려줘").endDate()).isNull();
        assertThat(edit("99999일 미뤄줘").budget()).isEqualTo(300_000);
    }

    @Test
    void 무작위로_섞어도_예외가_없고_결과는_항상_허용_범위_안이다() {
        String[] words = {"예산", "말고", "하루", "더", "줄여", "미뤄줘", "당겨", "999999999", "30만원", "명", "한 명", "빠졌어", "박",
                "2박", "부산", "강릉", "날짜", "바꿔", "까지", "28일", "1월 2일", "바다", "빼고", "인당", "숙소도", "어디든", "일주일", "0", "~"};
        ConditionValidator validator = new ConditionValidator(TestFixtures.REGIONS, 14);
        CourseConditions empty = new CourseConditions(null, null, null, null, null, null, null, null);
        Random random = new Random(7);
        for (int i = 0; i < 20_000; i++) {
            StringBuilder sb = new StringBuilder();
            for (int j = random.nextInt(8); j >= 0; j--) {
                sb.append(words[random.nextInt(words.length)]).append(random.nextBoolean() ? " " : "");
            }
            CourseConditions previous = i % 4 == 0 ? empty : PREVIOUS;
            assertThatCode(() -> assertThat(validator.validate(editor.edit(sb.toString(), TODAY, previous), TODAY)).isEmpty())
                    .as(sb.toString()).doesNotThrowAnyException();
        }
    }
}
