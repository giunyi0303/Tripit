package com.tripit.course.product;

import com.tripit.condition.ProductType;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 추천 후보로 읽은 매물(products). 시각은 한국 시간으로 바꿔 담는다.
 *
 * <p>STAY는 startAt=체크인, endAt=체크아웃. 시각이 00:00이면 기본 체크인·체크아웃 시각으로 본다.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Product {

    private Long id;
    private ProductType type;
    private String title;
    private String regionCode;
    private String status;
    private int version;
    private LocalDateTime startAt;
    private LocalDateTime endAt;
    private double lat;
    private double lng;
    private int people;
    private int originPrice;
    private int transferPrice;
    /** 대표 사진 주소. 없으면 null */
    private String thumbnailUrl;

    public double discountRate() {
        return originPrice <= 0 ? 0 : 1 - (double) transferPrice / originPrice;
    }

    public String searchableText() {
        return title;
    }
}
