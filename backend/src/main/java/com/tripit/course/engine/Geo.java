package com.tripit.course.engine;

public final class Geo {

    private static final double EARTH_RADIUS_KM = 6371.0;

    private Geo() {
    }

    /** 하버사인 직선거리(km). 탐색 중에는 경로 API 대신 이것만 쓴다 (노션 4장). */
    public static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** 직선거리로 이동시간(분)을 추정한다: 직선거리 × 보정계수 ÷ 속도. 경로 API가 없거나 실패했을 때도 쓴다. */
    public static double estimateMinutes(double km, double detourFactor, double speedKmh) {
        return km * detourFactor / speedKmh * 60;
    }
}
