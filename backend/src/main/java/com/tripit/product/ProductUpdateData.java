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
}