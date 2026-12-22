package com.tripit.product;

import java.time.OffsetDateTime;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ProductUpdateRequest {

    private String title;               // 상품명
    private Integer price;              // 판매가 (원)
    private Integer originalPrice;      // 원가 (선택)
    private Integer capacity;           // 이용 가능 인원
    private OffsetDateTime usageStartAt; // 이용 시작 시각
    private OffsetDateTime usageEndAt;   // 이용 종료 시각
    private OffsetDateTime saleEndsAt;   // 판매 마감 시각
    // 이용 장소를 바꿀 때만 셋 다 보낸다. 셋 다 없으면 기존 장소를 그대로 둔다
    private String region;               // 지역 코드
    private Double latitude;             // 위도
    private Double longitude;            // 경도
}