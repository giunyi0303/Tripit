package com.tripit.external.place;

import java.util.List;

/**
 * 주변 장소 검색 추상화. 구현은 TourAPI 하나.
 */
public interface PlaceClient {

    /** 키가 없으면 false. 이때는 빈 일정 채우기를 생략한다 (실패로 세지 않음). */
    boolean enabled();

    /**
     * 좌표 반경 안의 장소를 가까운 순으로.
     *
     * @throws com.tripit.external.ExternalApiException 타임아웃, HTTP 오류, 응답 형식 오류
     */
    List<Place> nearby(double lat, double lng, int radiusMeters, PlaceType type);
}
