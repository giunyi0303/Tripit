package com.tripit.course.engine;

import com.tripit.course.product.Product;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 엔진이 찾은 유효한 상품 조합 하나.
 */
public record CourseCandidate(LocalDate startDate, LocalDate endDate, List<Product> products,
                              CourseMetrics metrics, double score) {

    public Set<Long> productIds() {
        return products.stream().map(Product::getId).collect(Collectors.toUnmodifiableSet());
    }

    /** 상품 구성이 같으면 같은 코스로 본다 (날짜 유연성으로 시작일만 다른 경우 포함). */
    public String key() {
        return products.stream().map(Product::getId).sorted().toList().toString();
    }
}
