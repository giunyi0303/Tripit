package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import com.tripit.region.RegionRegistry;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 2단계 검증: 스키마로는 못 거르는 업무 규칙.
 * LLM 출력 검증과 recommend 요청 검증에 같이 쓴다.
 */
@Component
public class ConditionValidator {

    private static final List<String> DATES = List.of("startDate", "endDate");
    /** 양도 매물이 있을 수 없는 먼 날짜. 막지 않으면 DB가 담을 수 없는 날짜까지 조회하게 된다. */
    private static final int MAX_YEARS_AHEAD = 3;

    private final RegionRegistry regionRegistry;
    private final int maxTripNights;

    public ConditionValidator(RegionRegistry regionRegistry,
                              @Value("${tripit.course.max-trip-nights:14}") int maxTripNights) {
        this.regionRegistry = regionRegistry;
        this.maxTripNights = maxTripNights;
    }

    /** null 필드는 "모름"으로 보고 검사하지 않는다. */
    public List<String> validate(CourseConditions c, LocalDate today) {
        return check(c, today).stream().map(Violation::message).toList();
    }

    /** 걸린 규칙과 관련된 필드. 날짜는 어느 쪽이 틀렸는지 알 수 없어 시작일과 종료일을 함께 준다. */
    public Set<String> invalidFields(CourseConditions c, LocalDate today) {
        return check(c, today).stream().flatMap(v -> v.fields().stream()).collect(Collectors.toSet());
    }

    public boolean isAllowedNights(int nights) {
        return nights >= 0 && nights <= maxTripNights;
    }

    private record Violation(String message, List<String> fields) {
    }

    private List<Violation> check(CourseConditions c, LocalDate today) {
        List<Violation> errors = new ArrayList<>();
        if (c.startDate() != null && c.startDate().isBefore(today)) {
            errors.add(new Violation("startDate가 기준일(" + today + ")보다 과거", DATES));
        }
        if (isTooFar(c.startDate(), today) || isTooFar(c.endDate(), today)) {
            errors.add(new Violation("여행 날짜가 " + MAX_YEARS_AHEAD + "년보다 먼 미래", DATES));
        } else if (c.startDate() != null && c.endDate() != null) {
            if (c.endDate().isBefore(c.startDate())) {
                errors.add(new Violation("endDate가 startDate보다 앞섬", DATES));
            } else if (!isAllowedNights(c.nights())) {
                errors.add(new Violation("여행 기간이 " + maxTripNights + "박을 넘음", DATES));
            }
        }
        if (c.people() != null && (c.people() < 1 || c.people() > 10)) {
            errors.add(new Violation("people은 1~10", List.of("people")));
        }
        if (c.budget() != null && c.budget() <= 0) {
            errors.add(new Violation("budget은 양수", List.of("budget")));
        }
        if (c.region() != null && !regionRegistry.exists(c.region())) {
            errors.add(new Violation("허용 목록에 없는 region: " + c.region(), List.of("region")));
        }
        if (c.flexibleDays() < 0 || c.flexibleDays() > 7) {
            errors.add(new Violation("flexibleDays는 0~7", List.of("flexibleDays")));
        }
        if (c.avoid().stream().anyMatch(c.preferences()::contains)) {
            errors.add(new Violation("같은 태그가 preferences와 avoid에 함께 있음", List.of("avoid")));
        }
        if (c.pace() != null && !CourseConditions.PACES.contains(c.pace())) {
            errors.add(new Violation("pace는 RELAXED, PACKED 또는 null", List.of("pace")));
        }
        if (!CourseConditions.FIXABLE_FIELDS.containsAll(c.fixedFields())) {
            errors.add(new Violation("fixedFields는 dates, region, budget 중에서", List.of("fixedFields")));
        }
        if (c.requiredActivities().stream().anyMatch(c.avoid()::contains)) {
            errors.add(new Violation("같은 활동이 requiredActivities와 avoid에 함께 있음", List.of("requiredActivities")));
        }
        boolean onlyStay = c.productTypes().equals(List.of(ProductType.STAY));
        if (!c.requiredActivities().isEmpty() && onlyStay) {
            errors.add(new Violation("숙박권만 찾으면서 requiredActivities가 있음", List.of("requiredActivities")));
        }
        if (c.travelStyle() != null && !CourseConditions.TRAVEL_STYLES.contains(c.travelStyle())) {
            errors.add(new Violation("travelStyle은 VALUE, REST, ACTIVE 또는 null", List.of("travelStyle")));
        }
        if (c.stayPolicy() != null && !CourseConditions.STAY_POLICIES.contains(c.stayPolicy())) {
            errors.add(new Violation("stayPolicy는 ALL_NIGHTS 또는 null", List.of("stayPolicy")));
        } else if (c.stayPolicy() != null && !c.productTypes().isEmpty() && !c.productTypes().contains(ProductType.STAY)) {
            errors.add(new Violation("숙박권을 빼면서 stayPolicy가 ALL_NIGHTS", List.of("stayPolicy")));
        }
        return errors;
    }

    private static boolean isTooFar(LocalDate date, LocalDate today) {
        return date != null && date.isAfter(today.plusYears(MAX_YEARS_AHEAD));
    }
}
