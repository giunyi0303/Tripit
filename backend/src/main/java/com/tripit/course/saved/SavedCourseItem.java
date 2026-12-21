package com.tripit.course.saved;

import com.tripit.condition.ProductType;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/** 저장한 매물(course_items)과 그 매물의 현재 정보(products). 시각은 DB에 저장된 UTC다. */
@Getter
@Setter
public class SavedCourseItem {

    private long productId;
    private int dayNo;
    private int seq;
    private int priceSnapshot;
    private int productVersion;

    private ProductType type;
    private String title;
    private String regionCode;
    private LocalDateTime startAt;
    private LocalDateTime endAt;
    private Double lat;
    private Double lng;
    private int currentPrice;
    private int currentVersion;
    private boolean sellable;
}
