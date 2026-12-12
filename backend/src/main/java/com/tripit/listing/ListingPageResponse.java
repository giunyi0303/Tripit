package com.tripit.listing;

import java.util.List;
import lombok.Value;

@Value
public class ListingPageResponse {
    List<ListingSummaryResponse> items;
    int page;
    int size;
    long totalElements;
    long totalPages;
}
