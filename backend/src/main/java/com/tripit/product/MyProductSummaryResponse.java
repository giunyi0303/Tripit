package com.tripit.product;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MyProductSummaryResponse {

    private long id;           // 상세 화면을 열 때 사용할 매물 번호
    private String title;      // 상품명
    private String type;       // 상품 유형 (STAY, EXPERIENCE, TICKET)
    private String thumbnailUrl; // 대표 사진. 없으면 null
    private String regionName; // 지역 이름. 없으면 null
    private int price;         // 판매가 (원)
    private Integer originalPrice; // 원래 구매 가격. 없으면 null
    private int capacity;      // 이용 가능 인원
    private String usageStartAt; // 이용 시작 시각
    private String usageEndAt;   // 이용 종료 시각
    private String status;     // 판매 상태
    private String saleEndsAt; // 판매 마감 시각 (ISO 8601)
}