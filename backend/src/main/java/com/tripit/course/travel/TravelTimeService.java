package com.tripit.course.travel;

import com.tripit.common.cache.CacheStore;
import com.tripit.course.CourseProperties;
import com.tripit.course.engine.Geo;
import com.tripit.course.product.Product;
import com.tripit.external.ExternalApiConfig;
import com.tripit.external.ExternalApiException;
import com.tripit.external.ExternalApiProperties;
import com.tripit.external.route.RouteClient;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 구간 이동시간 조회. 캐시 → 카카오모빌리티(병렬, 시간 예산 안에서) → 실패하면 직선거리 추정 (노션 4장, 12장).
 *
 * <p>캐시 키는 반올림한 출발·도착 좌표. 경로 API 결과만 캐시하고 추정치는 캐시하지 않는다.
 */
@Slf4j
@Component
public class TravelTimeService {

    private final RouteClient routeClient;
    private final CacheStore<LegKey, Integer> cache;
    private final ExecutorService executor;
    private final CourseProperties courseProps;
    private final int precision;

    public TravelTimeService(RouteClient routeClient, CacheStore<LegKey, Integer> travelTimeCache,
                             @Qualifier(ExternalApiConfig.EXTERNAL_CALL_EXECUTOR) ExecutorService executor,
                             CourseProperties courseProps, ExternalApiProperties externalProps) {
        this.routeClient = routeClient;
        this.cache = travelTimeCache;
        this.executor = executor;
        this.courseProps = courseProps;
        this.precision = externalProps.kakaoMobility().coordinatePrecision();
    }

    public LegKey key(Product from, Product to) {
        return key(from.getLat(), from.getLng(), to.getLat(), to.getLng());
    }

    public LegKey key(double fromLat, double fromLng, double toLat, double toLng) {
        return new LegKey(round(fromLat), round(fromLng), round(toLat), round(toLng));
    }

    /**
     * @param deadline 이 시간 안에 오지 않은 API 호출은 버리고 추정치를 쓴다
     * @param allowApi false면 API를 부르지 않는다 (시간 예산을 다 쓴 경우). 캐시는 그대로 쓴다
     */
    public Lookup lookup(Collection<LegKey> keys, Duration deadline, boolean allowApi) {
        long started = System.nanoTime();
        Map<LegKey, LegTime> times = new HashMap<>();
        Map<LegKey, Future<Integer>> pending = new LinkedHashMap<>();
        int cacheHits = 0;
        for (LegKey key : new LinkedHashSet<>(keys)) {
            if (key.samePlace()) {
                times.put(key, new LegTime(0, Source.SAME_PLACE));
                continue;
            }
            Optional<Integer> cached = cache.get(key);
            if (cached.isPresent()) {
                times.put(key, new LegTime(cached.get(), Source.CACHE));
                cacheHits++;
            } else if (!routeClient.enabled() || !allowApi) {
                times.put(key, new LegTime(estimate(key), Source.ESTIMATED));
            } else {
                pending.put(key, CompletableFuture.supplyAsync(
                        () -> routeClient.drivingMinutes(key.fromLat(), key.fromLng(), key.toLat(), key.toLng()), executor));
            }
        }

        long deadlineNanos = started + deadline.toNanos();
        int failures = 0;
        for (Map.Entry<LegKey, Future<Integer>> entry : pending.entrySet()) {
            LegKey key = entry.getKey();
            try {
                int minutes = entry.getValue().get(Math.max(0, deadlineNanos - System.nanoTime()), TimeUnit.NANOSECONDS);
                cache.put(key, minutes);
                times.put(key, new LegTime(minutes, Source.API));
            } catch (TimeoutException e) {
                entry.getValue().cancel(true);
                failures++;
                times.put(key, new LegTime(estimate(key), Source.FAILED));
            } catch (ExecutionException e) {
                failures++;
                times.put(key, new LegTime(estimate(key), Source.FAILED));
                Throwable cause = e.getCause();
                log.debug("이동시간 조회 실패 {} {}", key, cause instanceof ExternalApiException ex ? ex.kind() : cause);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failures++;
                times.put(key, new LegTime(estimate(key), Source.FAILED));
            }
        }
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;
        return new Lookup(times, new Stats(pending.size(), cacheHits, failures, elapsedMs));
    }

    /** 직선거리 × 보정계수 ÷ 속도 (조합 엔진과 같은 추정식). */
    int estimate(LegKey key) {
        double km = Geo.haversineKm(key.fromLat(), key.fromLng(), key.toLat(), key.toLng());
        return (int) Math.ceil(Geo.estimateMinutes(km, courseProps.detourFactor(), courseProps.travelSpeedKmh()));
    }

    private double round(double v) {
        double scale = Math.pow(10, precision);
        return Math.round(v * scale) / scale;
    }

    public record LegKey(double fromLat, double fromLng, double toLat, double toLng) {

        boolean samePlace() {
            return fromLat == toLat && fromLng == toLng;
        }
    }

    public enum Source {
        SAME_PLACE,
        CACHE,
        API,
        /** 키가 없거나 시간 예산을 다 써서 직선거리로 추정 */
        ESTIMATED,
        /** 호출했지만 실패해서 직선거리로 추정 */
        FAILED;

        public boolean real() {
            return this == SAME_PLACE || this == CACHE || this == API;
        }
    }

    public record LegTime(int minutes, Source source) {
    }

    /**
     * @param apiCalls 이번 조회에서 실제로 보낸 API 호출 수
     */
    public record Stats(int apiCalls, int cacheHits, int failures, long elapsedMs) {

        public static final Stats EMPTY = new Stats(0, 0, 0, 0);

        public Stats plus(Stats o) {
            return new Stats(apiCalls + o.apiCalls, cacheHits + o.cacheHits, failures + o.failures, elapsedMs + o.elapsedMs);
        }
    }

    public record Lookup(Map<LegKey, LegTime> times, Stats stats) {
    }
}
