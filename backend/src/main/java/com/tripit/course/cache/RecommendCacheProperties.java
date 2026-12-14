package com.tripit.course.cache;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 조건 → 추천 결과 캐시.
 *
 * @param ttl 추천된 매물이 바뀌면 다시 탐색하지만, 새로 올라온 매물은 TTL이 지나야 반영된다. 그래서 짧게 둔다
 */
@ConfigurationProperties("tripit.course.recommend-cache")
public record RecommendCacheProperties(Duration ttl, long maxSize) {

    public RecommendCacheProperties {
        ttl = ttl == null ? Duration.ofMinutes(10) : ttl;
        maxSize = maxSize <= 0 ? 2000 : maxSize;
    }

    public static RecommendCacheProperties defaults() {
        return new RecommendCacheProperties(null, 0);
    }
}
