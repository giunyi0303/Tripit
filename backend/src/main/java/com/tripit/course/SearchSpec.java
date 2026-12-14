package com.tripit.course;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 한 번의 탐색 조건. 조건 완화를 거치며 바뀐다.
 *
 * @param excludedSellerId 이 회원이 올린 매물은 뺀다. 뺄 것이 없으면 null
 */
public record SearchSpec(
        LocalDate startDate,
        LocalDate endDate,
        int people,
        int budget,
        String region,
        boolean includeNeighbors,
        List<ProductType> productTypes,
        List<String> preferences,
        int flexibleDays,
        Long excludedSellerId
) {

    public static SearchSpec from(CourseConditions c) {
        return from(c, null);
    }

    public static SearchSpec from(CourseConditions c, Long excludedSellerId) {
        return new SearchSpec(c.startDate(), c.endDate(), c.people(), c.budget(), c.region(), false,
                c.productTypes(), c.preferences(), c.flexibleDays(), excludedSellerId);
    }

    /** 후보 조회 범위: 날짜 유연성만큼 앞뒤로 넓힌다. */
    public LocalDateTime windowFrom() {
        return startDate.minusDays(flexibleDays).atStartOfDay();
    }

    public LocalDateTime windowTo() {
        return endDate.plusDays(flexibleDays + 1L).atStartOfDay();
    }

    SearchSpec withFlexibleDays(int days) {
        return new SearchSpec(startDate, endDate, people, budget, region, includeNeighbors, productTypes, preferences, days,
                excludedSellerId);
    }

    SearchSpec withNeighbors() {
        return new SearchSpec(startDate, endDate, people, budget, region, true, productTypes, preferences, flexibleDays,
                excludedSellerId);
    }

    SearchSpec withBudget(int newBudget) {
        return new SearchSpec(startDate, endDate, people, newBudget, region, includeNeighbors, productTypes, preferences, flexibleDays,
                excludedSellerId);
    }
}
