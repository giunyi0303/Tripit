package com.tripit.product;

import java.time.LocalDateTime;

import lombok.Value;

@Value
public class ProductUpdateData {

    String title;
    int price;
    Integer originalPrice;
    int capacity;
    LocalDateTime usageStartUtc;
    LocalDateTime usageEndUtc;
    LocalDateTime saleEndsUtc;
    String region;      // null이면 장소를 바꾸지 않는다
    String regionName;
    Double latitude;
    Double longitude;
}