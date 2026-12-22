package com.tripit.product;

import java.time.OffsetDateTime;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ProductDetailResponse {

    private Long id;                      // 상품 ID
    private DeliveryMethod deliveryMethod;
    private String title;                 // 상품명
    private String type;                  // 상품 유형 (STAY, EXPERIENCE, TICKET)
    private Integer price;                // 양도 판매가 (원)
    private Integer originalPrice;        // 기존 구매가 (원, 선택)
    private Integer capacity;             // 이용 가능 인원
    private OffsetDateTime usageStartAt;  // 이용 시작 시각
    private OffsetDateTime usageEndAt;    // 이용 종료 시각
    private OffsetDateTime saleEndsAt;    // 판매 마감 시각
    private String status;                // 판매 상태
    private String regionName;            // 화면에 표시할 지역명
    private String thumbnailUrl;          // 대표 이미지 주소
    private Long sellerId;
    private String sellerNickname;       // 공개용 판매자 닉네임
}