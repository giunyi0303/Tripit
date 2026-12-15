package com.tripit.course.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * @param startDate 날짜 유연성(flexibleDays)이나 날짜 완화로 요청과 다를 수 있다
 * @param region 코스 지역 코드 (코스 하나는 한 지역 안에서만 만든다)
 * @param fillers 빈 일정 채우기로 넣은 TourAPI 관광지·음식점. TourAPI 키가 없거나 실패하면 빈 목록
 * @param score 다양성 감점까지 반영한 점수 (rank 순서와 일치)
 * @param travelEstimated 매물 사이 이동시간 검증에 직선거리 추정치가 섞였는지. 카카오모빌리티 키가 없거나 실패하면 true
 */
public record CourseDto(
        int rank,
        LocalDate startDate,
        LocalDate endDate,
        String region,
        List<CourseItemDto> items,
        List<FillerDto> fillers,
        int totalPrice,
        int totalOriginPrice,
        double score,
        boolean travelEstimated
) {
}
