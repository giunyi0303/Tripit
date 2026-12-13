package com.tripit.product;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MyProductSummaryResponse {

    private long id;           // 상세 화면을 열 때 사용할 매물 번호
    private String title;      // 상품명
    private int price;         // 판매가 (원)
    private String status;     // 판매 상태
    private String saleEndsAt; // 판매 마감 시각 (ISO 8601)
}