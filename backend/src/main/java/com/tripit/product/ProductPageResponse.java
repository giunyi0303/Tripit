package com.tripit.product;

import java.util.List;
import lombok.Value;

@Value
public class ProductPageResponse {
    List<ProductSummaryResponse> items;
    int page;
    int size;
    long totalElements;
    long totalPages;
}
