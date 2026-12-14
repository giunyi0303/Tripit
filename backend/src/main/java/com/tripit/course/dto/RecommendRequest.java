package com.tripit.course.dto;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.util.List;

/**
 * recommend 요청 본문. 조건 JSON과 같은 형식이고, 필수 값은 모두 채워져 있어야 한다.
 */
public record RecommendRequest(
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @NotNull @Min(1) @Max(10) Integer people,
        @NotNull @Positive Integer budget,
        String region,
        List<@NotNull ProductType> productTypes,
        List<@NotNull String> preferences,
        @Min(0) @Max(7) Integer flexibleDays
) {

    public CourseConditions toConditions() {
        return new CourseConditions(startDate, endDate, people, budget, region, productTypes, preferences, flexibleDays);
    }
}
