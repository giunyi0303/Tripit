package com.tripit.support;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.tripit.ai.parse.ConditionValidator;
import com.tripit.ai.parse.RuleConditionEditor;
import com.tripit.ai.parse.RuleConditionParser;
import com.tripit.common.cache.CaffeineCacheStore;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.condition.ProductType;
import com.tripit.course.CourseProperties;
import com.tripit.course.cache.RecommendCacheProperties;
import com.tripit.course.cache.RecommendResultStore;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseSelector;
import com.tripit.course.filler.FillerProperties;
import com.tripit.course.filler.ScheduleFiller;
import com.tripit.course.product.Product;
import com.tripit.course.product.ProductStatus;
import com.tripit.course.travel.TravelTimeService;
import com.tripit.course.travel.ScheduleTravel;
import com.tripit.course.travel.TravelTimeVerifier;
import com.tripit.course.travel.VerifyProperties;
import com.tripit.external.ExternalApiException;
import com.tripit.external.ExternalApiProperties;
import com.tripit.external.place.Place;
import com.tripit.external.place.PlaceClient;
import com.tripit.external.place.PlaceType;
import com.tripit.external.route.RouteClient;
import com.tripit.region.RegionRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public final class TestFixtures {

    public static final ObjectMapper OBJECT_MAPPER = JsonMapper.builder().build();
    public static final RegionRegistry REGIONS = new RegionRegistry(OBJECT_MAPPER);
    public static final PreferenceTagRegistry PREFERENCE_TAGS = new PreferenceTagRegistry(OBJECT_MAPPER);

    public static final RuleConditionParser RULE_PARSER = new RuleConditionParser(REGIONS, PREFERENCE_TAGS);
    public static final RuleConditionEditor RULE_EDITOR =
            new RuleConditionEditor(RULE_PARSER, REGIONS, PREFERENCE_TAGS, new ConditionValidator(REGIONS, 14));

    private static final AtomicLong IDS = new AtomicLong(1000);

    public static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "test-external");
        thread.setDaemon(true);
        return thread;
    });
    public static final ExternalApiProperties EXTERNAL = new ExternalApiProperties(null, null);

    /** 키가 없는 상태의 카카오모빌리티 (호출하지 않고 직선거리 추정). */
    public static final RouteClient NO_ROUTE_API = new RouteClient() {
        @Override
        public boolean enabled() {
            return false;
        }

        @Override
        public int drivingMinutes(double fromLat, double fromLng, double toLat, double toLng) {
            throw new ExternalApiException(ExternalApiException.Kind.NETWORK_ERROR, "키 없음");
        }
    };

    /** 키가 없는 상태의 TourAPI (빈 일정 채우기 생략). */
    public static final PlaceClient NO_PLACE_API = new PlaceClient() {
        @Override
        public boolean enabled() {
            return false;
        }

        @Override
        public List<Place> nearby(double lat, double lng, int radiusMeters, PlaceType type) {
            throw new ExternalApiException(ExternalApiException.Kind.NETWORK_ERROR, "키 없음");
        }
    };

    public static TravelTimeService travelTimes(RouteClient client, CourseProperties props) {
        return new TravelTimeService(client, new CaffeineCacheStore<>(Duration.ofHours(1), 1000), EXECUTOR, props, EXTERNAL);
    }

    public static TravelTimeVerifier verifier(RouteClient client, CourseProperties props, CombinationEngine engine) {
        return new TravelTimeVerifier(travelTimes(client, props), new CourseSelector(props.score().diversityPenalty()),
                engine, VerifyProperties.defaults());
    }

    public static ScheduleTravel scheduleTravel(RouteClient client, CourseProperties props) {
        return new ScheduleTravel(travelTimes(client, props), VerifyProperties.defaults());
    }

    public static ScheduleFiller filler(PlaceClient client, CombinationEngine engine) {
        return filler(client, engine, LocalDateTime.of(2026, 12, 14, 9, 0));
    }

    public static ScheduleFiller filler(PlaceClient client, CombinationEngine engine, LocalDateTime now) {
        ZoneId seoul = ZoneId.of("Asia/Seoul");
        Clock clock = Clock.fixed(now.atZone(seoul).toInstant(), seoul);
        return new ScheduleFiller(client, new CaffeineCacheStore<>(Duration.ofHours(1), 1000), EXECUTOR, engine,
                PREFERENCE_TAGS, FillerProperties.defaults(), clock);
    }

    public static RecommendResultStore store() {
        RecommendCacheProperties props = RecommendCacheProperties.defaults();
        return new RecommendResultStore(new CaffeineCacheStore<>(props.ttl(), props.maxSize()),
                new CaffeineCacheStore<>(Duration.ofHours(1), 1000));
    }

    private TestFixtures() {
    }

    /** H2에 없는 MySQL 함수 UTC_TIMESTAMP(6)를 대신한다. */
    public static LocalDateTime utcTimestamp(int precision) {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    /** 강릉 시내 기준 좌표. */
    public static final double LAT = 37.7519;
    public static final double LNG = 128.8761;

    public static Product stay(LocalDateTime checkIn, LocalDateTime checkOut, int price, int originPrice) {
        return product(ProductType.STAY, checkIn, checkOut, price, originPrice, LAT, LNG);
    }

    public static Product activity(LocalDateTime start, LocalDateTime end, int price, int originPrice) {
        return product(ProductType.EXPERIENCE, start, end, price, originPrice, LAT + 0.01, LNG + 0.01);
    }

    public static Product product(ProductType type, LocalDateTime start, LocalDateTime end, int price, int originPrice,
                                  double lat, double lng) {
        long id = IDS.incrementAndGet();
        return Product.builder()
                .id(id)
                .type(type)
                .title(type + "-" + id)
                .regionCode("GANGNEUNG")
                .status(ProductStatus.ON_SALE)
                .version(1)
                .startAt(start)
                .endAt(end)
                .lat(lat)
                .lng(lng)
                .people(2)
                .originPrice(originPrice)
                .transferPrice(price)
                .build();
    }

    public static String utcDateFormat(java.time.LocalDateTime value, String pattern) {
        return value == null ? null : value.format(
                java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'")
        );
    }
}
