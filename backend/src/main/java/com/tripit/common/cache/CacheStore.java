package com.tripit.common.cache;

import java.util.Optional;

/**
 * 캐시 추상화. 지금은 Caffeine(로컬 메모리) 구현만 있고,
 * 다중 서버나 재시작 후 유지가 필요해지면 Redis 구현체를 추가해 교체한다.
 */
public interface CacheStore<K, V> {

    Optional<V> get(K key);

    void put(K key, V value);

    void invalidate(K key);

    void invalidateAll();

    CacheMetrics metrics();

    record CacheMetrics(long hitCount, long missCount, double hitRate, long size) {
    }
}
