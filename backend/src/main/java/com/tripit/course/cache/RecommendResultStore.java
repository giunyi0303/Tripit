package com.tripit.course.cache;

import com.tripit.common.cache.CacheStore;
import java.util.Optional;

/**
 * 추천 결과 저장소.
 *
 * <ul>
 *   <li>조건 캐시: 조건 → 코스 목록. 같은 조건이 다시 오면 탐색 없이 돌려준다.
 *       매물이 바뀌었는지는 꺼내 쓰는 쪽(CourseRecommendService)이 DB와 비교해 확인한다.</li>
 *   <li>세션: requestId → 그 요청의 결과. 추천 이유·코스 저장용이며, 사용자가 보고 있는 화면을
 *       깨지 않도록 매물이 바뀌어도 그대로 둔다. 구매 직전 version 비교가 최종 방어선이다.</li>
 * </ul>
 */
public class RecommendResultStore {

    private final CacheStore<String, CachedRecommendation> byConditions;
    private final CacheStore<String, RecommendSession> sessions;

    public RecommendResultStore(CacheStore<String, CachedRecommendation> byConditions,
                                CacheStore<String, RecommendSession> sessions) {
        this.byConditions = byConditions;
        this.sessions = sessions;
    }

    public Optional<CachedRecommendation> findByConditions(String key) {
        return byConditions.get(key);
    }

    public void putByConditions(String key, CachedRecommendation value) {
        byConditions.put(key, value);
    }

    public void saveSession(RecommendSession session) {
        sessions.put(session.requestId(), session);
    }

    public Optional<RecommendSession> findSession(String requestId) {
        return requestId == null ? Optional.empty() : sessions.get(requestId);
    }

    /** 테스트용: 조건 캐시를 전부 비운다 (세션은 그대로). */
    public void clearConditionCache() {
        byConditions.invalidateAll();
    }
}
