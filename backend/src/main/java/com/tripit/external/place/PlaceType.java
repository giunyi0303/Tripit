package com.tripit.external.place;

/**
 * 빈 일정 채우기에 쓰는 장소 유형과 TourAPI 관광타입 코드 (contentTypeId).
 */
public enum PlaceType {
    ATTRACTION("12"),
    RESTAURANT("39");

    private final String contentTypeId;

    PlaceType(String contentTypeId) {
        this.contentTypeId = contentTypeId;
    }

    public String contentTypeId() {
        return contentTypeId;
    }
}
