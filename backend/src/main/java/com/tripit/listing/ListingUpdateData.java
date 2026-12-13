package com.tripit.listing;

import java.time.LocalDateTime;

import lombok.Value;

@Value
public class ListingUpdateData {

    String title;
    int price;
    Integer originalPrice;
    int capacity;
    LocalDateTime usageStartUtc;
    LocalDateTime usageEndUtc;
    LocalDateTime saleEndsUtc;
}