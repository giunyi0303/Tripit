package com.tripit.external.route;

/**
 * 자동차 경로 API 추상화. 구현은 카카오모빌리티 하나.
 */
public interface RouteClient {

    /** 키가 없으면 false. 이때는 호출하지 않고 직선거리로 추정한다 (실패로 세지 않음). */
    boolean enabled();

    /**
     * @return 자동차 이동시간(분, 올림)
     * @throws com.tripit.external.ExternalApiException 타임아웃, HTTP 오류, 경로 없음
     */
    int drivingMinutes(double fromLat, double fromLng, double toLat, double toLng);
}
