package com.tripit.common.config;

import com.tripit.ai.parse.ParseProperties;
import com.tripit.ai.parse.ParseResult;
import com.tripit.ai.reason.ReasonsResponse;
import com.tripit.common.cache.CacheStore;
import com.tripit.common.cache.CaffeineCacheStore;
import com.tripit.course.CourseProperties;
import com.tripit.course.cache.CachedRecommendation;
import com.tripit.course.cache.RecommendCacheProperties;
import com.tripit.course.cache.RecommendResultStore;
import com.tripit.course.cache.RecommendSession;
import com.tripit.course.filler.ScheduleFiller;
import com.tripit.course.travel.TravelTimeService;
import com.tripit.external.ExternalApiProperties;
import com.tripit.external.place.Place;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 캐시는 모두 Caffeine(로컬 메모리). Redis로 바꿀 때는 이 설정의 구현체만 교체한다.
 */
@Configuration
public class CacheConfig {

    /** 프롬프트 버전 + 기준일 + 정규화 문장 → parse 결과. */
    @Bean
    public CacheStore<String, ParseResult> parseCache(ParseProperties props) {
        return new CaffeineCacheStore<>(props.cache().ttl(), props.cache().maxSize());
    }

    /** requestId → 추천 결과. 추천 이유 생성(reasons)과 코스 저장에서 다시 꺼내 쓴다. */
    @Bean
    public CacheStore<String, RecommendSession> recommendSessionCache(CourseProperties props) {
        return new CaffeineCacheStore<>(props.resultCache().ttl(), props.resultCache().maxSize());
    }

    /** 조건 → 추천 결과. 상품 상태가 바뀌면 이벤트로 지운다. */
    @Bean
    public CacheStore<String, CachedRecommendation> recommendConditionCache(RecommendCacheProperties props) {
        return new CaffeineCacheStore<>(props.ttl(), props.maxSize());
    }

    @Bean
    public RecommendResultStore recommendResultStore(CacheStore<String, CachedRecommendation> recommendConditionCache,
                                                     CacheStore<String, RecommendSession> recommendSessionCache,
                                                     RecommendCacheProperties props) {
        return new RecommendResultStore(recommendConditionCache, recommendSessionCache, props);
    }

    /** requestId → 추천 이유. 추천 결과와 같이 만료된다. */
    @Bean
    public CacheStore<String, ReasonsResponse> reasonCache(CourseProperties props) {
        return new CaffeineCacheStore<>(props.resultCache().ttl(), props.resultCache().maxSize());
    }

    /** 반올림한 출발·도착 좌표 → 자동차 이동시간(분). 카카오모빌리티 결과만 넣는다. */
    @Bean
    public CacheStore<TravelTimeService.LegKey, Integer> travelTimeCache(ExternalApiProperties props) {
        ExternalApiProperties.CacheSpec spec = props.kakaoMobility().cache();
        return new CaffeineCacheStore<>(spec.ttl(), spec.maxSize());
    }

    /** 장소 유형 + 반올림한 기준 좌표 → TourAPI 주변 장소. */
    @Bean
    public CacheStore<ScheduleFiller.PlaceQuery, List<Place>> placeCache(ExternalApiProperties props) {
        ExternalApiProperties.CacheSpec spec = props.tourApi().cache();
        return new CaffeineCacheStore<>(spec.ttl(), spec.maxSize());
    }
}
