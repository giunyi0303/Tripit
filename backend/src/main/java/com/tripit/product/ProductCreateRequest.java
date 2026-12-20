package com.tripit.product;

import java.time.OffsetDateTime;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ProductCreateRequest {

    private DeliveryMethod deliveryMethod;
    private String title;               // 양도글 제목
    private String type;                // 상품 유형 코드 (STAY, EXPERIENCE, TICKET)
    private Integer price;              // 양도 판매가 (원)
    private Integer originalPrice;      // 원래 구매 가격 (원, 선택 입력)
    private Integer capacity;           // 이용 가능 인원 (명)
    private OffsetDateTime usageStartAt; // 상품 이용 시작 시각 (예: 숙소 체크인)
    private OffsetDateTime usageEndAt;   // 상품 이용 종료 시각 (예: 숙소 체크아웃)
    private OffsetDateTime saleEndsAt;   // 양도 구매를 받을 수 있는 마감 시각
    private String region;               // 이용 장소의 지역 코드 (선택 입력, 없으면 코스 추천에서 빠짐)
    private String regionName;           // 지역 이름 (요청 값은 쓰지 않고 서버가 지역 코드로 채움)
    private Double latitude;             // 이용 장소의 위도
    private Double longitude;            // 이용 장소의 경도
}
