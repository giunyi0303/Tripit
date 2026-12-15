package com.tripit.ai.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.tripit.condition.CourseConditions;
import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 규칙 파서는 LLM이 실패했을 때 마지막으로 쓰므로 어떤 문장에도 예외를 던지면 안 된다. */
class RuleConditionParserRobustnessTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private static final List<String> PIECES = List.of("강릉", "부산 말고", "서울에서 출발", "제주", "혼자", "둘이", "두세 명", "0명",
            "12명", "성인 2명", "아이 한 명", "내일", "모레부터", "다음 주 토요일", "이번 주말", "12월 31일", "2월 30일", "13월 45일",
            "12/27", "99/99", "0/0", "26일까지", "1박 2일", "0박", "100박", "당일치기", "이박삼일", "하룻밤", "30만 원", "삼십만 원", "0원",
            "1인당", "1박당", "20만~30만 원", "1,000,000원", "5천 원", "만 원", "이상", "숙소만", "숙소 빼고", "앞뒤 3일", "앞뒤 99일", "바다",
            "~", "-", "/", "\n", "🏖️", "'; DROP TABLE products; --", "{\"people\":3}", "null", "２명", "3 0 만원");

    private final RuleConditionParser parser = new RuleConditionParser(TestFixtures.REGIONS, TestFixtures.PREFERENCE_TAGS);

    @ParameterizedTest
    @ValueSource(strings = {
            "99999999999명이서 강릉", "99999999999인 여행", "성인 99999999999명", "내일부터 99999999999박", "둘이 99999999999999999999원",
            "둘이 99999999999999999999만 원", "99999999999999999999천 원", "앞뒤 99999999999일 조정", "12월 99999999999일",
            "99999999999999999999만~99999999999999999999만 원", "내일부터 2147483647박 둘이 1박당 30만 원", "구구구구구구구구구구구구만 원"})
    void 너무_큰_숫자가_들어와도_예외를_던지지_않는다(String sentence) {
        assertThatCode(() -> parser.parseConditions(sentence, TODAY)).doesNotThrowAnyException();
    }

    @Test
    void 표현을_무작위로_섞어도_예외를_던지지_않고_금액과_날짜가_거꾸로_되지_않는다() {
        Random random = new Random(7);
        for (int i = 0; i < 20_000; i++) {
            StringBuilder sentence = new StringBuilder();
            for (int n = random.nextInt(8); n >= 0; n--) {
                sentence.append(PIECES.get(random.nextInt(PIECES.size()))).append(random.nextBoolean() ? " " : "");
            }
            CourseConditions c;
            try {
                c = parser.parseConditions(sentence.toString(), TODAY);
            } catch (RuntimeException e) {
                throw new AssertionError("예외가 난 문장: " + sentence, e);
            }
            if (c.budget() != null) {
                assertThat(c.budget()).as(sentence.toString()).isPositive();
            }
            if (c.startDate() != null) {
                assertThat(c.startDate()).as(sentence.toString()).isAfterOrEqualTo(TODAY);
                if (c.endDate() != null) {
                    assertThat(c.endDate()).as(sentence.toString()).isAfterOrEqualTo(c.startDate());
                }
            }
            assertThat(c.flexibleDays()).as(sentence.toString()).isBetween(0, 7);
        }
    }

    @Test
    void 비어_있거나_조건이_없는_문장은_모든_필수값이_빠진_것으로_본다() {
        for (String sentence : new String[]{null, "", "   ", "안녕하세요", "ㅋㅋㅋㅋ", "?!@#$%"}) {
            assertThat(parser.parseConditions(sentence, TODAY).missingFields())
                    .as("%s", sentence).isEqualTo(CourseConditions.REQUIRED_FIELDS);
        }
    }
}
