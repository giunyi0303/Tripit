package com.tripit.course.engine;

import com.tripit.course.product.Product;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * @param preferenceMatchedIds 선호 태그와 맞는 상품 id
 * @param hasPreferences 요청에 선호 태그가 있었는지 (없으면 선호 가중치를 빼고 재정규화)
 * @param maxNodes 이번 탐색의 노드 상한
 */
public record EngineInput(LocalDate tripStart, LocalDate tripEnd, int budget, List<Product> candidates,
                          boolean hasPreferences, Set<Long> preferenceMatchedIds, int maxNodes) {
}
