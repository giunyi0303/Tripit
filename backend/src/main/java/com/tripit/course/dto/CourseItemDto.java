package com.tripit.course.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.tripit.condition.ProductType;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 코스에 들어간 양도 상품. version은 구매 직전 재검증용 (노션 9장).
 *
 * @param seq 그날 안의 순서. 빈 일정 채우기 장소(fillers)와 같은 순번을 나눠 쓴다
 * @param travelMinutesFromPrev 일정에서 바로 앞 장소(그날 첫 장소면 전날 밤 숙소)에서 오는 이동시간(분). 출발지를 모르면 null
 * @param travelMinutesEstimated travelMinutesFromPrev가 직선거리로 추정한 값인지
 * @param capacity 이용할 수 있는 최대 인원
 * @param thumbnailUrl 매물 대표 사진. 없으면 null
 * @param lat 이용 장소 위도. 지도에 표시한다
 * @param lng 이용 장소 경도
 */
public record CourseItemDto(
        Long productId,
        int version,
        ProductType type,
        String title,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime startAt,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime endAt,
        int price,
        int originPrice,
        int dayNo,
        int seq,
        Integer travelMinutesFromPrev,
        boolean travelMinutesEstimated,
        int capacity,
        String thumbnailUrl,
        double lat,
        double lng,
        List<String> tags
) {

    public CourseItemDto {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }

    /** 태그 없이 만든다. */
    public CourseItemDto(Long productId, int version, ProductType type, String title, LocalDateTime startAt,
                         LocalDateTime endAt, int price, int originPrice, int dayNo, int seq, Integer travelMinutesFromPrev,
                         boolean travelMinutesEstimated, int capacity, String thumbnailUrl, double lat, double lng) {
        this(productId, version, type, title, startAt, endAt, price, originPrice, dayNo, seq, travelMinutesFromPrev,
                travelMinutesEstimated, capacity, thumbnailUrl, lat, lng, null);
    }
}
