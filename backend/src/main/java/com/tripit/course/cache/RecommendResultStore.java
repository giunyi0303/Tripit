package com.tripit.course.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.tripit.common.cache.CacheStore;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;

/**
 * 추천 결과 저장소 (노션 9장 정합성 시퀀스의 "Caffeine 추천 캐시").
 *
 * <ul>
 *   <li>조건 캐시: 조건 → 코스 목록. 같은 조건이 다시 오면 탐색 없이 돌려준다.</li>
 *   <li>상품별 역인덱스: 상품 id → 그 상품이 든 조건 캐시 키. 상품이 팔리면 이걸로 해당 캐시만 지운다.</li>
 *   <li>세션: requestId → 그 요청의 결과. 추천 이유·코스 저장용이며, 상품이 팔려도 지우지 않는다.
 *       사용자가 보고 있는 화면을 깨지 않기 위함이고, 구매 직전 version 비교가 최종 방어선이다.</li>
 * </ul>
 *
 * <p>탐색하는 사이에 상품이 팔리면 낡은 결과가 캐시에 들어갈 수 있다. 그래서 탐색 전에 받은 토큰보다
 * 나중에 무효화된 상품이 결과에 있으면 캐시에 넣지 않는다.
 *
 * <p>Redis로 바꿀 때는 조건 캐시를 key-value, 역인덱스를 SET(SADD/SMEMBERS)으로 옮기면 된다.
 */
@Slf4j
public class RecommendResultStore {

    private final CacheStore<String, CachedRecommendation> byConditions;
    private final CacheStore<String, RecommendSession> sessions;
    private final Cache<Long, Set<String>> keysByProduct;
    private final Cache<Long, Long> invalidatedAt;
    private final AtomicLong sequence = new AtomicLong();

    public RecommendResultStore(CacheStore<String, CachedRecommendation> byConditions,
                                CacheStore<String, RecommendSession> sessions,
                                RecommendCacheProperties props) {
        this.byConditions = byConditions;
        this.sessions = sessions;
        this.keysByProduct = Caffeine.newBuilder().expireAfterWrite(props.ttl()).maximumSize(props.maxSize() * 20).build();
        this.invalidatedAt = Caffeine.newBuilder().expireAfterWrite(props.ttl()).maximumSize(100_000).build();
    }

    /** 탐색 시작 전에 받아 두는 토큰. putByConditions에 그대로 넘긴다. */
    public long token() {
        return sequence.get();
    }

    public Optional<CachedRecommendation> findByConditions(String key) {
        return byConditions.get(key);
    }

    /**
     * @return 캐시에 넣었으면 true. 탐색 중에 무효화된 상품이 들어 있으면 넣지 않는다
     */
    public boolean putByConditions(String key, CachedRecommendation value, long token) {
        Set<Long> productIds = value.productIds();
        for (Long id : productIds) {
            Long at = invalidatedAt.getIfPresent(id);
            if (at != null && at > token) {
                return false;
            }
        }
        byConditions.put(key, value);
        for (Long id : productIds) {
            keysByProduct.asMap().computeIfAbsent(id, k -> ConcurrentHashMap.newKeySet()).add(key);
        }
        return true;
    }

    /**
     * 상품이 든 조건 캐시를 지운다.
     *
     * @return 지운 조건 캐시 수
     */
    public int invalidateProduct(long productId) {
        invalidatedAt.put(productId, sequence.incrementAndGet());
        Set<String> keys = keysByProduct.asMap().remove(productId);
        if (keys == null) {
            return 0;
        }
        int removed = 0;
        for (String key : keys) {
            if (byConditions.get(key).isPresent()) {
                removed++;
            }
            byConditions.invalidate(key);
        }
        return removed;
    }

    public void saveSession(RecommendSession session) {
        sessions.put(session.requestId(), session);
    }

    public Optional<RecommendSession> findSession(String requestId) {
        return requestId == null ? Optional.empty() : sessions.get(requestId);
    }

    public CacheStore.CacheMetrics conditionCacheMetrics() {
        return byConditions.metrics();
    }

    /** 테스트·운영 도구용: 조건 캐시를 전부 비운다 (세션은 그대로). */
    public void clearConditionCache() {
        byConditions.invalidateAll();
        keysByProduct.invalidateAll();
    }
}
