package com.tripit.course.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

/**
 * 빈 일정 채우기로 넣은 TourAPI 장소 (노션 14장).
 *
 * @param contentType ATTRACTION(관광지) 또는 RESTAURANT(음식점)
 * @param suggestedStartAt 들르기를 권하는 시각 (음식점은 식사 시간대 시작, 관광지는 빈 시간 시작)
 * @param seq 그날 안의 순서. 양도 상품(items)과 같은 순번을 나눠 쓴다
 * @param travelMinutesFromPrev 일정에서 바로 앞 장소에서 오는 이동시간(분). 출발지를 모르면 null
 * @param travelMinutesEstimated travelMinutesFromPrev가 직선거리로 추정한 값인지
 */
public record FillerDto(
        String contentId,
        String contentType,
        String title,
        double lat,
        double lng,
        String address,
        String imageUrl,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime suggestedStartAt,
        int dayNo,
        int seq,
        Integer travelMinutesFromPrev,
        boolean travelMinutesEstimated
) {
}
