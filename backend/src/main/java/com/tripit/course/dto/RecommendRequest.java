package com.tripit.course.dto;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/**
 * recommend 요청 본문. 모든 값이 선택이고, 비운 조건은 빼고 추천한다.
 *
 * @param nights 날짜를 정하지 않았을 때의 여행 길이(박). 비우면 1박
 */
public record RecommendRequest(
        LocalDate startDate,
        LocalDate endDate,
        @Min(0) @Max(14) Integer nights,
        @Min(1) @Max(10) Integer people,
        @Positive Integer budget,
        String region,
        List<@NotNull ProductType> productTypes,
        List<@NotNull String> preferences,
        @Min(0) @Max(7) Integer flexibleDays,
        List<@NotNull String> avoid,
        @Pattern(regexp = "RELAXED|PACKED") String pace,
        List<@NotNull @Pattern(regexp = "dates|region|budget") String> fixedFields,
        @Size(max = 5) List<@NotNull String> requiredActivities,
        @Pattern(regexp = "ALL_NIGHTS") String stayPolicy,
        @Pattern(regexp = "VALUE|REST|ACTIVE") String travelStyle,
        @Positive Long anchorProductId
) {

    /** 중심 매물 없이 만든다. */
    public RecommendRequest(LocalDate startDate, LocalDate endDate, Integer nights, Integer people, Integer budget,
                            String region, List<ProductType> productTypes, List<String> preferences, Integer flexibleDays,
                            List<String> avoid, String pace, List<String> fixedFields, List<String> requiredActivities,
                            String stayPolicy, String travelStyle) {
        this(startDate, endDate, nights, people, budget, region, productTypes, preferences, flexibleDays, avoid, pace,
                fixedFields, requiredActivities, stayPolicy, travelStyle, null);
    }

    /** 희망사항(제외, 일정 밀도, 고정 조건) 없이 만든다. */
    public RecommendRequest(LocalDate startDate, LocalDate endDate, Integer nights, Integer people, Integer budget,
                            String region, List<ProductType> productTypes, List<String> preferences, Integer flexibleDays) {
        this(startDate, endDate, nights, people, budget, region, productTypes, preferences, flexibleDays, null, null, null);
    }

    /** 꼭 할 활동과 숙소 조건 없이 만든다. */
    public RecommendRequest(LocalDate startDate, LocalDate endDate, Integer nights, Integer people, Integer budget,
                            String region, List<ProductType> productTypes, List<String> preferences, Integer flexibleDays,
                            List<String> avoid, String pace, List<String> fixedFields) {
        this(startDate, endDate, nights, people, budget, region, productTypes, preferences, flexibleDays, avoid, pace,
                fixedFields, null, null, null);
    }

    public CourseConditions toConditions() {
        return new CourseConditions(startDate, endDate, people, budget, region, productTypes, preferences, flexibleDays,
                avoid, pace, fixedFields, requiredActivities, stayPolicy, travelStyle);
    }
}
