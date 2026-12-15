package com.tripit.condition;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 노션 6장 "조건 JSON 스키마". LLM 출력 검증, recommend 요청 본문, 평가셋 정답이 모두 이 형식을 쓴다.
 * 필드가 null이면 값을 알 수 없다는 뜻 (region만 예외: null은 "어디든").
 *
 * @param avoid 피하고 싶은 취향 태그 ("등산은 싫어" → 산). 이 태그와 맞는 매물은 후보에서 뺀다
 * @param pace 일정 밀도. RELAXED(여유롭게) 또는 PACKED(알차게). null이면 보통
 * @param fixedFields 조건을 넓히거나 대안을 제안할 때 바꾸면 안 되는 조건 (dates, region, budget)
 */
public record CourseConditions(
        LocalDate startDate,
        LocalDate endDate,
        Integer people,
        Integer budget,
        String region,
        List<ProductType> productTypes,
        List<String> preferences,
        Integer flexibleDays,
        List<String> avoid,
        String pace,
        List<String> fixedFields
) {

    public static final String RELAXED = "RELAXED";
    public static final String PACKED = "PACKED";
    public static final List<String> PACES = List.of(RELAXED, PACKED);
    public static final List<String> FIXABLE_FIELDS = List.of("dates", "region", "budget");

    /** 값을 모르면 missingFields로 알려 주는 필드. 비어 있어도 그 조건을 빼고 추천할 수 있다. */
    public static final List<String> REQUIRED_FIELDS = List.of("startDate", "endDate", "people", "budget");

    public CourseConditions {
        productTypes = productTypes == null ? List.of() : List.copyOf(productTypes);
        preferences = preferences == null ? List.of() : List.copyOf(preferences);
        flexibleDays = flexibleDays == null ? 0 : flexibleDays;
        avoid = avoid == null ? List.of() : List.copyOf(avoid);
        fixedFields = fixedFields == null ? List.of() : List.copyOf(fixedFields);
    }

    /** 희망사항(제외, 일정 밀도, 고정 조건) 없이 만든다. */
    public CourseConditions(LocalDate startDate, LocalDate endDate, Integer people, Integer budget, String region,
                            List<ProductType> productTypes, List<String> preferences, Integer flexibleDays) {
        this(startDate, endDate, people, budget, region, productTypes, preferences, flexibleDays, null, null, null);
    }

    /** LLM이 돌려준 missingFields를 그대로 믿지 않고 서버가 다시 계산한다. */
    public List<String> missingFields() {
        List<String> missing = new ArrayList<>();
        if (startDate == null) {
            missing.add("startDate");
        }
        if (endDate == null) {
            missing.add("endDate");
        }
        if (people == null) {
            missing.add("people");
        }
        if (budget == null) {
            missing.add("budget");
        }
        return missing;
    }

    /** 지역, 날짜, 인원, 예산, 유형, 선호 중 아무것도 정하지 않았는지. */
    public boolean nothingChosen() {
        return startDate == null && endDate == null && people == null && budget == null && region == null
                && productTypes.isEmpty() && preferences.isEmpty() && avoid.isEmpty() && pace == null;
    }

    public Integer nights() {
        if (startDate == null || endDate == null) {
            return null;
        }
        return (int) ChronoUnit.DAYS.between(startDate, endDate);
    }

    public CourseConditions withDates(LocalDate start, LocalDate end) {
        return new CourseConditions(start, end, people, budget, region, productTypes, preferences, flexibleDays,
                avoid, pace, fixedFields);
    }

    public CourseConditions withBudget(Integer newBudget) {
        return new CourseConditions(startDate, endDate, people, newBudget, region, productTypes, preferences, flexibleDays,
                avoid, pace, fixedFields);
    }

    public CourseConditions withFlexibleDays(int days) {
        return new CourseConditions(startDate, endDate, people, budget, region, productTypes, preferences, days,
                avoid, pace, fixedFields);
    }

    /** 희망사항(제외, 일정 밀도, 고정 조건)만 바꾼다. */
    public CourseConditions withWishes(List<String> newAvoid, String newPace, List<String> newFixedFields) {
        return new CourseConditions(startDate, endDate, people, budget, region, productTypes, preferences, flexibleDays,
                newAvoid, newPace, newFixedFields);
    }
}
