package com.tripit.course.engine;

import com.tripit.course.product.Product;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * @param preferenceMatchedIds 선호 태그와 맞는 상품 id
 * @param hasPreferences 요청에 선호 태그가 있었는지 (없으면 선호 가중치를 빼고 재정규화)
 * @param maxNodes 이번 탐색의 노드 상한
 * @param today 사용일 임박 가산점의 기준일. null이면 가산점을 주지 않는다
 * @param requiredGroups 꼭 할 활동마다 그 활동인 상품 id. 코스는 묶음마다 하나 이상을 담아야 한다
 * @param allNights 모든 밤을 숙박으로 채운 코스만 낸다
 * @param preferenceGroups 요청한 선호 태그마다 그 태그와 맞는 상품 id. 비어 있으면 취향 충족률을 계산하지 않는다
 */
public record EngineInput(LocalDate tripStart, LocalDate tripEnd, int budget, List<Product> candidates,
                          boolean hasPreferences, Set<Long> preferenceMatchedIds, int maxNodes, LocalDate today,
                          List<Set<Long>> requiredGroups, boolean allNights, List<Set<Long>> preferenceGroups) {

    public EngineInput {
        requiredGroups = requiredGroups == null ? List.of() : List.copyOf(requiredGroups);
        preferenceGroups = preferenceGroups == null ? List.of() : List.copyOf(preferenceGroups);
    }

    /** 취향 충족률 없이 찾는다. */
    public EngineInput(LocalDate tripStart, LocalDate tripEnd, int budget, List<Product> candidates,
                       boolean hasPreferences, Set<Long> preferenceMatchedIds, int maxNodes, LocalDate today,
                       List<Set<Long>> requiredGroups, boolean allNights) {
        this(tripStart, tripEnd, budget, candidates, hasPreferences, preferenceMatchedIds, maxNodes, today, requiredGroups,
                allNights, List.of());
    }

    /** 꼭 할 활동과 숙소 조건 없이 찾는다. */
    public EngineInput(LocalDate tripStart, LocalDate tripEnd, int budget, List<Product> candidates,
                       boolean hasPreferences, Set<Long> preferenceMatchedIds, int maxNodes, LocalDate today) {
        this(tripStart, tripEnd, budget, candidates, hasPreferences, preferenceMatchedIds, maxNodes, today, List.of(), false);
    }

    /** 임박 가산점 없이 찾는다 (엔진 단위 테스트, 기준선 비교용). */
    public EngineInput(LocalDate tripStart, LocalDate tripEnd, int budget, List<Product> candidates,
                       boolean hasPreferences, Set<Long> preferenceMatchedIds, int maxNodes) {
        this(tripStart, tripEnd, budget, candidates, hasPreferences, preferenceMatchedIds, maxNodes, null);
    }
}
