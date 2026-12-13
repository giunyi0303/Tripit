package com.tripit.product;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ProductSummaryResponse {
    private Long id;                    // 매물 ID
    private String title;               // 양도글 제목
    private String type;                // 상품 유형 코드 (STAY, EXPERIENCE, TICKET)
    private String region;              // 지역 코드 (GANGNEUNG, BUSAN)
    private String regionName;          // 화면에 표시할 지역명
    private String thumbnailUrl;        // 대표 이미지 주소 (선택)
    private Integer price;              // 양도 판매가 (원)
    private Integer originalPrice;      // 원래 구매 가격 (원, 선택 입력)
    private Integer capacity;           // 이용 가능 인원 (명)
    private OffsetDateTime usageStartAt; // 상품 이용 시작 시각 (예: 숙소 체크인)
    private OffsetDateTime usageEndAt;   // 상품 이용 종료 시각 (예: 숙소 체크아웃)
    private OffsetDateTime saleEndsAt;   // 양도 구매를 받을 수 있는 마감 시각
    private BigDecimal latitude;        // 상품 위치의 위도
    private BigDecimal longitude;       // 상품 위치의 경도
}
