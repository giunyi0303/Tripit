package com.tripit.ai.parse;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class RuleConditionParserTest {

    /** 2026-12-11은 금요일. */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    private final RuleConditionParser parser = new RuleConditionParser(TestFixtures.REGIONS, TestFixtures.PREFERENCE_TAGS);

    private CourseConditions parse(String sentence) {
        return parser.parseConditions(sentence, TODAY);
    }

    @Test
    void 완전한_문장() {
        CourseConditions c = parse("12월 26일부터 1박 2일, 친구랑 둘이 30만 원으로 바다 보러 가고 싶어");

        assertThat(c.startDate()).isEqualTo("2026-12-26");
        assertThat(c.endDate()).isEqualTo("2026-12-27");
        assertThat(c.people()).isEqualTo(2);
        assertThat(c.budget()).isEqualTo(300_000);
        assertThat(c.region()).isNull();
        assertThat(c.preferences()).containsExactly("바다");
        assertThat(c.missingFields()).isEmpty();
    }

    @Test
    void 꼭_하고_싶은_활동과_싫은_활동을_취향과_따로_읽는다() {
        CourseConditions must = parse("12월 18일부터 강릉 1박 2일 둘이 30만원, 서핑은 꼭 하고 싶어");
        assertThat(must.preferences()).containsExactly("바다");
        assertThat(must.requiredActivities()).containsExactly("서핑");
        assertThat(must.avoid()).isEmpty();

        CourseConditions dislike = parse("12월 18일부터 강릉 1박 2일 둘이 30만원, 바다는 좋은데 서핑은 싫어");
        assertThat(dislike.preferences()).containsExactly("바다");
        assertThat(dislike.avoid()).containsExactly("서핑");
        assertThat(dislike.requiredActivities()).isEmpty();

        assertThat(parse("꼭 요트 타 보고 싶어").requiredActivities()).containsExactly("요트");
        assertThat(parse("요트 투어는 무조건 넣어줘").requiredActivities()).containsExactly("요트");
        assertThat(parse("서핑 강습은 별로야").avoid()).containsExactly("서핑");
        assertThat(parse("서핑 하고 싶어").requiredActivities()).isEmpty();
        assertThat(parse("등산은 싫어").avoid()).containsExactly("산");
    }

    @Test
    void 여행_스타일을_읽는다() {
        CourseConditions cheap = parse("최대한 싸게 다녀오고 싶어. 숙소는 잠만 잘 수 있으면 돼");
        assertThat(cheap.travelStyle()).isEqualTo(CourseConditions.VALUE);
        assertThat(cheap.stayPolicy()).isEqualTo(CourseConditions.ALL_NIGHTS); // 잠은 자야 한다
        assertThat(parse("가성비 좋은 곳으로").travelStyle()).isEqualTo(CourseConditions.VALUE);
        CourseConditions parents = parse("부모님 모시고 가는 여행이라 이동이 짧고 여유로웠으면 좋겠어");
        assertThat(parents.travelStyle()).isEqualTo(CourseConditions.REST);
        assertThat(parents.pace()).isEqualTo(CourseConditions.RELAXED);
        assertThat(parse("친구들이랑 하루 종일 놀고 싶어. 체험 많은 곳으로!").travelStyle()).isEqualTo(CourseConditions.ACTIVE);
        assertThat(parse("휴양하러 가서 푹 쉬고 싶어").travelStyle()).isEqualTo(CourseConditions.REST);
        // 여러 개면 먼저 말한 것
        assertThat(parse("가성비로 가되 체험 많은 곳").travelStyle()).isEqualTo(CourseConditions.VALUE);
        assertThat(parse("강릉 1박 2일 둘이 30만원").travelStyle()).isNull();
        assertThat(RuleConditionParser.unsupported("부모님 모시고 가성비로")).isEmpty();
    }

    @Test
    void 숙소_조건을_읽는다() {
        assertThat(parse("숙소는 무조건 있어야 해").stayPolicy()).isEqualTo(CourseConditions.ALL_NIGHTS);
        assertThat(parse("매일 숙소 필요해").stayPolicy()).isEqualTo(CourseConditions.ALL_NIGHTS);
        CourseConditions booked = parse("숙소는 이미 예약했어");
        assertThat(booked.productTypes()).containsExactly(ProductType.EXPERIENCE, ProductType.TICKET);
        assertThat(booked.stayPolicy()).isNull();
        assertThat(parse("이미 호텔 잡아 놨어").productTypes()).containsExactly(ProductType.EXPERIENCE, ProductType.TICKET);
        assertThat(parse("숙소는 있어야 해").productTypes()).isEmpty();
        assertThat(parse("강릉 1박 2일 둘이 30만원").stayPolicy()).isNull();
    }

    @Test
    void 싫다고_한_취향은_선호가_아니라_피할_취향이다() {
        assertThat(parse("강릉 1박 2일 등산은 싫어").preferences()).isEmpty();
        assertThat(parse("강릉 1박 2일 등산은 싫어").avoid()).containsExactly("산");
        assertThat(parse("바다는 이제 질렸어 맛집 위주로").avoid()).containsExactly("바다");
        assertThat(parse("바다는 이제 질렸어 맛집 위주로").preferences()).containsExactly("맛집");
        CourseConditions both = parse("바다 말고 산으로 등산 가고 싶어");
        assertThat(both.preferences()).containsExactly("산");
        assertThat(both.avoid()).containsExactly("바다");
    }

    @Test
    void 일정_밀도와_고정_조건() {
        assertThat(parse("이동 적게 여유롭게").pace()).isEqualTo("RELAXED");
        assertThat(parse("빡빡하지 않게 다니고 싶어").pace()).isEqualTo("RELAXED");
        assertThat(parse("알차게 돌고 싶어").pace()).isEqualTo("PACKED");
        assertThat(parse("바다 보러 가고 싶어").pace()).isNull();
        assertThat(parse("날짜는 고정이고 예산은 절대 넘으면 안 돼").fixedFields()).containsExactly("dates", "budget");
        assertThat(parse("부산 가고 싶어").fixedFields()).isEmpty();
    }

    @Test
    void 반영하지_못하는_희망사항() {
        assertThat(RuleConditionParser.unsupported("아이랑 강아지 데리고 실내 위주로 부모님도"))
                .containsExactly("반려동물 동반");
        // 아이 동반과 실내는 매물 태그로 반영한다
        assertThat(parse("아이랑 실내 위주로").preferences()).containsExactly("실내", "아이랑");
        assertThat(RuleConditionParser.unsupported("부산 1박 2일 바다")).isEmpty();
    }

    @Test
    void 빠진_값은_null이고_missingFields로_나온다() {
        CourseConditions c = parse("혼자 20만 원으로 여행 가고 싶어");

        assertThat(c.people()).isEqualTo(1);
        assertThat(c.budget()).isEqualTo(200_000);
        assertThat(c.missingFields()).containsExactly("startDate", "endDate");
    }

    @Test
    void 상대_날짜와_요일() {
        assertThat(parse("내일부터 2박 3일").startDate()).isEqualTo("2026-12-12");
        assertThat(parse("내일부터 2박 3일").endDate()).isEqualTo("2026-12-14");
        assertThat(parse("다음 주 금요일 당일치기").startDate()).isEqualTo("2026-12-18");
        assertThat(parse("다음 주 금요일 당일치기").endDate()).isEqualTo("2026-12-18");
        assertThat(parse("이번 주말 1박").startDate()).isEqualTo("2026-12-12");
        assertThat(parse("모레 출발").startDate()).isEqualTo("2026-12-13");
    }

    @Test
    void 연말을_넘는_일정은_종료일_연도를_올린다() {
        CourseConditions c = parse("12월 31일부터 1월 2일까지");

        assertThat(c.startDate()).isEqualTo("2026-12-31");
        assertThat(c.endDate()).isEqualTo("2027-01-02");
    }

    @Test
    void 지난_월일은_다음_해로_본다() {
        assertThat(parse("1월 9일 출발 3박 4일").startDate()).isEqualTo("2027-01-09");
        assertThat(parse("1월 9일 출발 3박 4일").endDate()).isEqualTo("2027-01-12");
    }

    @Test
    void 월_없이_쓴_종료일은_앞_날짜의_월을_따른다() {
        CourseConditions c = parse("12월 24일부터 26일까지");

        assertThat(c.startDate()).isEqualTo("2026-12-24");
        assertThat(c.endDate()).isEqualTo("2026-12-26");
    }

    @Test
    void 월_없이_쓴_일자는_다음으로_돌아오는_날이다() {
        LocalDate today = LocalDate.of(2026, 12, 14);
        RuleConditionParser rule = new RuleConditionParser(TestFixtures.REGIONS, TestFixtures.PREFERENCE_TAGS);

        assertThat(rule.parseConditions("20일 당일치기 둘이서", today).endDate()).isEqualTo("2026-12-20");
        assertThat(rule.parseConditions("28일부터 2박 3일", today).endDate()).isEqualTo("2026-12-30");
        assertThat(rule.parseConditions("3일에 1박", today).startDate()).isEqualTo("2027-01-03");
        assertThat(rule.parseConditions("26일 토요일 1박", today).startDate()).isEqualTo("2026-12-26");
        assertThat(rule.parseConditions("19~20일 3명", today).startDate()).isEqualTo("2026-12-19");
        assertThat(rule.parseConditions("12월 30~31일", today).endDate()).isEqualTo("2026-12-31");
        assertThat(rule.parseConditions("30일부터 2일까지", today).endDate()).isEqualTo("2027-01-02");
    }

    @Test
    void 내일모레는_모레고_1박_26일의_26일은_날짜다() {
        LocalDate today = LocalDate.of(2026, 12, 14);
        RuleConditionParser rule = new RuleConditionParser(TestFixtures.REGIONS, TestFixtures.PREFERENCE_TAGS);

        assertThat(rule.parseConditions("내일모레 당일치기", today).startDate()).isEqualTo("2026-12-16");
        assertThat(rule.parseConditions("내일모레 당일치기", today).endDate()).isEqualTo("2026-12-16");
        assertThat(rule.parseConditions("가평 1박 26일 토요일", today).startDate()).isEqualTo("2026-12-26");
        assertThat(rule.parseConditions("20일부터 1박 2일", today).endDate()).isEqualTo("2026-12-21");
    }

    @Test
    void 지난주와_앞뒤_일수와_1박당을_날짜나_기간으로_잘못_읽지_않는다() {
        LocalDate today = LocalDate.of(2026, 12, 14);
        RuleConditionParser rule = new RuleConditionParser(TestFixtures.REGIONS, TestFixtures.PREFERENCE_TAGS);

        assertThat(rule.parseConditions("지난주 토요일 당일치기", today).startDate()).isNull();
        assertThat(rule.parseConditions("12월 28일부터 1박, 앞뒤로 10일까지 괜찮아요", today).endDate()).isEqualTo("2026-12-29");
        assertThat(rule.parseConditions("12월 28일부터 1박, 앞뒤로 3일", today).flexibleDays()).isEqualTo(3);
        assertThat(rule.parseConditions("1박당 10만원으로 20일부터 2박", today).budget()).isEqualTo(200_000);
        assertThat(rule.parseConditions("20일 1박당 10만원", today).endDate()).isNull();
    }

    @Test
    void 기간을_뜻하는_일수는_날짜로_보지_않는다() {
        for (String sentence : new String[]{"1박 2일로 강릉", "3일 동안 제주", "3일 여행", "2~3일 정도 쉬고 싶어", "앞뒤 2일 조정 가능"}) {
            assertThat(parse(sentence).startDate()).as(sentence).isNull();
        }
    }

    @Test
    void 날짜_뒤의_요일은_설명으로_보고_무시한다() {
        CourseConditions c = parse("1월 2일 토요일에 1박");

        assertThat(c.startDate()).isEqualTo("2027-01-02");
        assertThat(c.endDate()).isEqualTo("2027-01-03");
    }

    @Test
    void 인원_정정_구성_모호함() {
        assertThat(parse("세 명, 아니 두 명이서").people()).isEqualTo(2);
        assertThat(parse("성인 2명이랑 아이 1명").people()).isEqualTo(3);
        assertThat(parse("두세 명이서").people()).isNull();
        assertThat(parse("가족끼리").people()).isNull();
        assertThat(parse("넷이서").people()).isEqualTo(4);
    }

    @Test
    void 예산_표현() {
        assertThat(parse("둘이 삼십만 원").budget()).isEqualTo(300_000);
        assertThat(parse("둘이서 1인당 5만 원").budget()).isEqualTo(100_000);
        assertThat(parse("1인당 15만 원").budget()).isNull();
        assertThat(parse("12월 19일 1박, 둘이 1박당 20만 원").budget()).isEqualTo(200_000);
        assertThat(parse("총 20만~30만 원").budget()).isEqualTo(300_000);
        assertThat(parse("20만 원 이상").budget()).isNull();
        assertThat(parse("150,000원").budget()).isEqualTo(150_000);
        assertThat(parse("예산 150만").budget()).isEqualTo(1_500_000);
    }

    @Test
    void 출발지와_제외_지역은_목적지가_아니다() {
        assertThat(parse("서울에서 출발해서 경주 가고 싶어").region()).isEqualTo("GYEONGBUK");
        assertThat(parse("부산 말고 속초로").region()).isEqualTo("GANGWON");
        assertThat(parse("부산이나 제주").region()).isNull();
        assertThat(parse("제주도 3박 4일").region()).isEqualTo("JEJU");
    }

    @Test
    void 지역명_안의_글자는_선호_태그로_잡지_않는다() {
        assertThat(parse("부산에 가고 싶어").preferences()).isEmpty();
        assertThat(parse("강릉 가서 서핑").preferences()).containsExactly("바다");
    }

    @Test
    void 상품_유형_한정과_날짜_유연성() {
        assertThat(parse("숙소만 50만 원").productTypes()).containsExactly(ProductType.STAY);
        assertThat(parse("숙소 빼고 체험이랑 입장권").productTypes()).containsExactly(ProductType.EXPERIENCE, ProductType.TICKET);
        assertThat(parse("체험 위주로").productTypes()).isEmpty();
        assertThat(parse("날짜는 앞뒤 하루 정도 조정 가능").flexibleDays()).isEqualTo(1);
        assertThat(parse("앞뒤 2일").flexibleDays()).isEqualTo(2);
    }

    @Test
    void 한글_숫자() {
        assertThat(RuleConditionParser.koreanNumber("삼십")).isEqualTo(30);
        assertThat(RuleConditionParser.koreanNumber("이십오")).isEqualTo(25);
        assertThat(RuleConditionParser.koreanNumber("백오십")).isEqualTo(150);
        assertThat(RuleConditionParser.koreanNumber("십")).isEqualTo(10);
    }
}
