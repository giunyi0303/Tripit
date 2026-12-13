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
}