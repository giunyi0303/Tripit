package com.tripit.course.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.tripit.condition.ProductType;
import java.time.LocalDateTime;

/**
 * 코스에 들어간 양도 상품. version은 구매 직전 재검증용 (노션 9장).
 *
 * @param seq 그날 안의 순서. 빈 일정 채우기 장소(fillers)와 같은 순번을 나눠 쓴다
 * @param travelMinutesFromPrev 직전 장소(전날 밤 숙소나 앞 체험)에서 오는 이동시간(분). 그날 첫 장소면 null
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
        Integer travelMinutesFromPrev
) {
}
