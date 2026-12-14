package com.tripit.external.location;

/** @param region 추천에서 쓰는 지역 코드 (data/regions.json) */
public record Location(String name, String address, String region, String regionName, double latitude, double longitude) {
}
