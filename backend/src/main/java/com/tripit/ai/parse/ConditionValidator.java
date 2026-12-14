package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;
import com.tripit.region.RegionRegistry;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 2단계 검증: 스키마로는 못 거르는 업무 규칙.
 * LLM 출력 검증과 recommend 요청 검증에 같이 쓴다.
 */
@Component
public class ConditionValidator {

    private final RegionRegistry regionRegistry;
    private final int maxTripNights;

    public ConditionValidator(RegionRegistry regionRegistry,
                              @Value("${tripit.course.max-trip-nights:14}") int maxTripNights) {
        this.regionRegistry = regionRegistry;
        this.maxTripNights = maxTripNights;
    }

    /** null 필드는 "모름"으로 보고 검사하지 않는다. */
    public List<String> validate(CourseConditions c, LocalDate today) {
        List<String> errors = new ArrayList<>();
        if (c.startDate() != null && c.startDate().isBefore(today)) {
            errors.add("startDate가 기준일(" + today + ")보다 과거");
        }
        if (c.startDate() != null && c.endDate() != null) {
            if (c.endDate().isBefore(c.startDate())) {
                errors.add("endDate가 startDate보다 앞섬");
            } else if (c.nights() > maxTripNights) {
                errors.add("여행 기간이 " + maxTripNights + "박을 넘음");
            }
        }
        if (c.people() != null && (c.people() < 1 || c.people() > 10)) {
            errors.add("people은 1~10");
        }
        if (c.budget() != null && c.budget() <= 0) {
            errors.add("budget은 양수");
        }
        if (c.region() != null && !regionRegistry.exists(c.region())) {
            errors.add("허용 목록에 없는 region: " + c.region());
        }
        if (c.flexibleDays() < 0 || c.flexibleDays() > 7) {
            errors.add("flexibleDays는 0~7");
        }
        return errors;
    }
}
