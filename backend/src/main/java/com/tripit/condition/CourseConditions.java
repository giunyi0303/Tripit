package com.tripit.condition;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 노션 6장 "조건 JSON 스키마". LLM 출력 검증, recommend 요청 본문, 평가셋 정답이 모두 이 형식을 쓴다.
 * 필드가 null이면 값을 알 수 없다는 뜻 (region만 예외: null은 "어디든").
 */
public record CourseConditions(
        LocalDate startDate,
        LocalDate endDate,
        Integer people,
        Integer budget,
        String region,
        List<ProductType> productTypes,
        List<String> preferences,
        Integer flexibleDays
) {

    /** 값을 모르면 missingFields로 알려 주는 필드. 비어 있어도 그 조건을 빼고 추천할 수 있다. */
    public static final List<String> REQUIRED_FIELDS = List.of("startDate", "endDate", "people", "budget");

    public CourseConditions {
        productTypes = productTypes == null ? List.of() : List.copyOf(productTypes);
        preferences = preferences == null ? List.of() : List.copyOf(preferences);
        flexibleDays = flexibleDays == null ? 0 : flexibleDays;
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
                && productTypes.isEmpty() && preferences.isEmpty();
    }

    public Integer nights() {
        if (startDate == null || endDate == null) {
            return null;
        }
        return (int) ChronoUnit.DAYS.between(startDate, endDate);
    }

    public CourseConditions withDates(LocalDate start, LocalDate end) {
        return new CourseConditions(start, end, people, budget, region, productTypes, preferences, flexibleDays);
    }

    public CourseConditions withBudget(Integer newBudget) {
        return new CourseConditions(startDate, endDate, people, newBudget, region, productTypes, preferences, flexibleDays);
    }

    public CourseConditions withFlexibleDays(int days) {
        return new CourseConditions(startDate, endDate, people, budget, region, productTypes, preferences, days);
    }
}
