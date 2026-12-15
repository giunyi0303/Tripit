package com.tripit.course.engine;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * 탐색 과정 숫자. 발표와 성능 확인용이고 추천 결과에는 영향이 없다.
 *
 * @param candidates 엔진에 들어온 후보 매물 수
 * @param usable 그중 여행 기간 안에 들어가는 매물 수
 * @param possibleCombinations 쓸 수 있는 매물을 넣거나 빼는 모든 경우의 수 (2^usable - 1). 가지치기 없이 모두 훑을 때의 탐색 범위
 * @param validCombinations 제약을 모두 지켜 점수를 매긴 조합 수 (탐색 노드)
 * @param rejected 매물을 넣으려다 버린 횟수. 버리면 그 아래 조합을 모두 건너뛴다
 * @param truncated 노드 상한에 걸려 탐색을 끊었는지
 */
public record EngineStats(int candidates, int usable, double possibleCombinations, long validCombinations,
                          Map<PruneReason, Long> rejected, boolean truncated) {

    public static final EngineStats EMPTY = new EngineStats(0, 0, 0, 0, Map.of(), false);

    public EngineStats {
        EnumMap<PruneReason, Long> copy = new EnumMap<>(PruneReason.class);
        for (PruneReason reason : PruneReason.values()) {
            copy.put(reason, rejected.getOrDefault(reason, 0L));
        }
        rejected = Collections.unmodifiableMap(copy);
    }

    public long rejectedTotal() {
        return rejected.values().stream().mapToLong(Long::longValue).sum();
    }

    /** 여러 여행(지역·출발일)을 탐색한 숫자를 더한다. */
    public EngineStats plus(EngineStats other) {
        EnumMap<PruneReason, Long> sum = new EnumMap<>(PruneReason.class);
        for (PruneReason reason : PruneReason.values()) {
            sum.put(reason, rejected.get(reason) + other.rejected().get(reason));
        }
        return new EngineStats(candidates + other.candidates, usable + other.usable,
                possibleCombinations + other.possibleCombinations, validCombinations + other.validCombinations,
                sum, truncated || other.truncated);
    }
}
