package com.tripit.course;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.IntStream;
import lombok.AccessLevel;
import lombok.With;

/**
 * 한 번의 탐색 조건. 조건 완화를 거치며 바뀐다. 사용자가 정하지 않은 조건은 여기에서 "제한 없음"으로 바꾼다.
 *
 * @param startDate 여행 시작일. 날짜를 정하지 않았으면 찾아볼 기간의 첫날
 * @param endDate 여행 종료일. 날짜를 정하지 않았으면 찾아볼 기간의 마지막 날
 * @param excludedSellerId 이 회원이 올린 매물은 뺀다. 뺄 것이 없으면 null
 * @param openNights 날짜를 정하지 않았을 때 찾아볼 여행 길이(박). 앞에서부터 코스가 나올 때까지 찾는다. 날짜를 정했으면 비어 있다
 * @param avoid 이 취향 태그와 맞는 매물은 후보에서 뺀다
 * @param pace 일정 밀도 (RELAXED, PACKED). null이면 보통
 * @param fixedFields 바꾸면 안 되는 조건. 조건 완화와 대안 제안에서 건드리지 않는다
 * @param requiredActivities 꼭 할 활동. 코스마다 하나씩은 담는다
 * @param allNights 모든 밤을 숙박으로 채운 코스만 낸다
 * @param travelStyle 여행 스타일 (VALUE, REST, ACTIVE). 점수 가중치와 빈 일정 채우기를 바꾼다. null이면 보통
 * @param keptProductIds 코스에 꼭 넣을 매물 (중심 매물, 저장 코스를 고칠 때 남길 매물)
 */
@With(AccessLevel.PACKAGE)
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
        Long excludedSellerId,
        List<Integer> openNights,
        List<String> avoid,
        String pace,
        List<String> fixedFields,
        List<String> requiredActivities,
        boolean allNights,
        String travelStyle,
        List<Long> keptProductIds
) {

    public SearchSpec {
        keptProductIds = keptProductIds == null ? List.of() : List.copyOf(keptProductIds);
    }

    static final int NO_BUDGET_LIMIT = Integer.MAX_VALUE;
    /** 날짜를 정하지 않으면 오늘부터 이 기간 안의 매물로 찾는다. */
    private static final int OPEN_DAYS = 60;
    private static final int DEFAULT_NIGHTS = 1;
    private static final int MAX_DEFAULT_NIGHTS = 3;

    /** @param nights 날짜 대신 정한 여행 길이(박). 두 날짜가 모두 있으면 쓰지 않는다 */
    public static SearchSpec from(CourseConditions c, Integer nights, LocalDate today, Long excludedSellerId) {
        boolean noStay = !c.productTypes().isEmpty() && !c.productTypes().contains(ProductType.STAY);
        int length = nights != null ? nights : noStay ? 0 : DEFAULT_NIGHTS;
        LocalDate start = c.startDate();
        LocalDate end = c.endDate();
        boolean open = start == null && end == null;
        if (open) {
            start = today;
            end = today.plusDays(OPEN_DAYS);
        } else if (end == null) {
            end = start.plusDays(length);
        } else if (start == null) {
            start = end.minusDays(length).isBefore(today) ? today : end.minusDays(length);
        }
        List<Integer> openNights = !open ? List.of()
                : nights != null ? List.of(nights) : IntStream.rangeClosed(length, MAX_DEFAULT_NIGHTS).boxed().toList();
        return new SearchSpec(start, end, c.people() == null ? 1 : c.people(),
                c.budget() == null ? NO_BUDGET_LIMIT : c.budget(), c.region(), false,
                c.productTypes(), c.preferences(), open ? 0 : c.flexibleDays(), excludedSellerId, openNights,
                c.avoid(), c.pace(), c.fixedFields(), c.requiredActivities(), CourseConditions.ALL_NIGHTS.equals(c.stayPolicy()),
                c.travelStyle(), List.of());
    }

    public boolean hasOpenDates() {
        return !openNights.isEmpty();
    }

    /** 이미 만든 코스의 날짜로 좁힌다. */
    SearchSpec withTrip(LocalDate start, LocalDate end) {
        return withStartDate(start).withEndDate(end).withFlexibleDays(0).withOpenNights(List.of());
    }

    /** 후보 조회 범위: 날짜 유연성만큼 앞뒤로 넓힌다. */
    public LocalDateTime windowFrom() {
        return startDate.minusDays(flexibleDays).atStartOfDay();
    }

    public LocalDateTime windowTo() {
        return endDate.plusDays(flexibleDays + 1L).atStartOfDay();
    }
}
