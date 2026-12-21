package com.tripit.course.saved;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.tripit.condition.ProductType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 저장한 코스 상세. 코스의 시각은 추천 응답과 같이 한국 시간이다.
 *
 * @param totalPrice 저장할 때의 총액
 */
public record SavedCourseDetail(
        long id,
        String title,
        LocalDate startDate,
        LocalDate endDate,
        int people,
        int budget,
        int totalPrice,
        String reason,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime savedAt,
        List<Item> items,
        List<Filler> fillers
) {

    /**
     * @param price 저장할 때의 가격
     * @param currentPrice 지금 가격
     * @param seq 그날 안의 순서. fillers와 같은 순번을 나눠 쓴다
     * @param travelMinutesFromPrev 일정에서 바로 앞 장소에서 오는 이동시간(분). 출발지를 모르면 null
     * @param travelMinutesEstimated travelMinutesFromPrev가 직선거리로 추정한 값인지
     * @param lat 이용 장소 위도. 지도에 표시한다. 매물에 좌표가 없으면 null
     * @param lng 이용 장소 경도
     */
    public record Item(
            long productId,
            ProductType type,
            String title,
            @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime startAt,
            @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime endAt,
            int price,
            int currentPrice,
            Availability availability,
            int dayNo,
            int seq,
            Integer travelMinutesFromPrev,
            boolean travelMinutesEstimated,
            Double lat,
            Double lng
    ) {
    }

    /** 저장할 때 추천한 주변 장소. 들르는 시각은 저장하지 않는다. */
    public record Filler(String contentId, String contentType, String title, Double lat, Double lng, int dayNo, int seq,
                         Integer travelMinutesFromPrev, boolean travelMinutesEstimated) {
    }

    public enum Availability {
        /** 저장할 때와 같은 내용으로 판매 중 */
        ON_SALE,
        /** 판매 중이지만 저장한 뒤 판매자가 수정함 */
        CHANGED,
        /** 판매 중지, 판매 완료 또는 마감 */
        ENDED
    }
}
