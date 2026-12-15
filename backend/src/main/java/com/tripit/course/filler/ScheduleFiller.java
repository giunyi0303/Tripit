package com.tripit.course.filler;

import com.tripit.common.cache.CacheStore;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.engine.Geo;
import com.tripit.course.plan.CoursePlan;
import com.tripit.course.product.Product;
import com.tripit.external.ExternalApiConfig;
import com.tripit.external.ExternalApiException;
import com.tripit.external.place.Place;
import com.tripit.external.place.PlaceClient;
import com.tripit.external.place.PlaceType;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 빈 일정 채우기 (노션 14장). 양도 상품 사이 빈 시간에 TourAPI 관광지·음식점을 넣는다.
 *
 * <ul>
 *   <li>하루(09:00~21:00) 중 2시간 이상 빈 시간대만 채운다. 오늘이면 이미 지난 시간은 뺀다.</li>
 *   <li>빈 시간이 11:30~13:30, 17:30~19:30에 걸치면 음식점을 먼저, 나머지는 관광지.</li>
 *   <li>직전 일정 장소(없으면 직후 장소)에서 반경 5km 이내, 하루 최대 3곳, 선호 태그와 맞는 장소 우선.</li>
 *   <li>채운 장소는 직선거리로만 검사하고 경로 API는 다시 부르지 않는다.</li>
 * </ul>
 * TourAPI 호출이 하나라도 실패한 코스는 채우기를 생략한다 (노션 12장: fillers=[]).
 */
@Slf4j
@Component
public class ScheduleFiller {

    /** 액티비티형 여행에서 하루에 더 채우는 관광지 수 */
    private static final int ACTIVE_EXTRA = 2;

    /** TourAPI가 관광지로 주지만 일정에 넣을 곳이 아닌 시설. */
    private static final Pattern FACILITY = Pattern.compile("화장실|주차장|안내소|안내센터|휴게소");

    private final PlaceClient placeClient;
    private final CacheStore<PlaceQuery, List<Place>> cache;
    private final ExecutorService executor;
    private final CombinationEngine engine;
    private final PreferenceTagRegistry preferenceTags;
    private final FillerProperties props;
    private final Clock clock;

    public ScheduleFiller(PlaceClient placeClient, CacheStore<PlaceQuery, List<Place>> placeCache,
                          @Qualifier(ExternalApiConfig.EXTERNAL_CALL_EXECUTOR) ExecutorService executor,
                          CombinationEngine engine, PreferenceTagRegistry preferenceTags, FillerProperties props,
                          Clock clock) {
        this.placeClient = placeClient;
        this.cache = placeCache;
        this.executor = executor;
        this.engine = engine;
        this.preferenceTags = preferenceTags;
        this.props = props;
        this.clock = clock;
    }

    /**
     * 코스 여러 개를 한꺼번에 채운다. 필요한 TourAPI 조회를 모아 병렬로 부른다.
     *
     * @return 코스 key → 채우기 결과
     */
    public Result fillAll(List<CourseCandidate> courses, List<String> preferences) {
        return fillAll(courses, preferences, null);
    }

    /**
     * @param travelStyle 여행 스타일. REST(휴양)는 식사 자리만 채우고 나머지 빈 시간은 쉬는 시간으로 둔다.
     *                    ACTIVE(액티비티)는 하루에 관광지를 두 곳 더 채운다. null이면 보통
     */
    public Result fillAll(List<CourseCandidate> courses, List<String> preferences, String travelStyle) {
        long started = System.nanoTime();
        if (!placeClient.enabled()) {
            Map<String, CourseFill> empty = new HashMap<>();
            courses.forEach(c -> empty.put(c.key(), CourseFill.EMPTY));
            return new Result(empty, Stats.EMPTY);
        }

        Map<String, List<Slot>> slotsByCourse = new LinkedHashMap<>();
        Set<PlaceQuery> queries = new LinkedHashSet<>();
        for (CourseCandidate course : courses) {
            List<Slot> slots = slots(CoursePlan.of(course, engine), travelStyle);
            slotsByCourse.put(course.key(), slots);
            slots.forEach(s -> queries.add(query(s)));
        }

        Map<PlaceQuery, List<Place>> places = new HashMap<>();
        Set<PlaceQuery> failed = new HashSet<>();
        Map<PlaceQuery, Future<List<Place>>> pending = new LinkedHashMap<>();
        int cacheHits = 0;
        int radiusMeters = (int) Math.round(props.radiusKm() * 1000) + 1000; // 키 좌표 반올림 오차만큼 넉넉히
        for (PlaceQuery q : queries) {
            Optional<List<Place>> cached = cache.get(q);
            if (cached.isPresent()) {
                places.put(q, cached.get());
                cacheHits++;
            } else {
                pending.put(q, CompletableFuture.supplyAsync(
                        () -> placeClient.nearby(q.lat(), q.lng(), radiusMeters, q.type()), executor));
            }
        }
        long deadlineNanos = started + props.deadline().toNanos();
        for (Map.Entry<PlaceQuery, Future<List<Place>>> entry : pending.entrySet()) {
            try {
                List<Place> result = entry.getValue().get(Math.max(0, deadlineNanos - System.nanoTime()), TimeUnit.NANOSECONDS);
                cache.put(entry.getKey(), List.copyOf(result));
                places.put(entry.getKey(), result);
            } catch (TimeoutException e) {
                entry.getValue().cancel(true);
                failed.add(entry.getKey());
            } catch (ExecutionException e) {
                failed.add(entry.getKey());
                Throwable cause = e.getCause();
                log.debug("TourAPI 조회 실패 {} {}", entry.getKey(), cause instanceof ExternalApiException ex ? ex.kind() : cause);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failed.add(entry.getKey());
            }
        }

        Map<String, CourseFill> fills = new HashMap<>();
        for (Map.Entry<String, List<Slot>> entry : slotsByCourse.entrySet()) {
            List<Slot> slots = entry.getValue();
            if (slots.stream().anyMatch(s -> failed.contains(query(s)))) {
                fills.put(entry.getKey(), new CourseFill(List.of(), true));
            } else {
                fills.put(entry.getKey(), new CourseFill(assign(slots, places, preferences), false));
            }
        }
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;
        return new Result(fills, new Stats(pending.size(), cacheHits, failed.size(), elapsedMs));
    }

    // ------------------------------------------------------------------
    // 빈 시간대 찾기
    // ------------------------------------------------------------------

    List<Slot> slots(CoursePlan plan) {
        return slots(plan, null);
    }

    /** 채울 자리 목록. 음식점 먼저, 그다음 관광지를 시간순으로 하루 최대 maxPerDay개. */
    List<Slot> slots(CoursePlan plan, String travelStyle) {
        boolean mealsOnly = CourseConditions.REST.equals(travelStyle);
        int maxPerDay = props.maxPerDay() + (CourseConditions.ACTIVE.equals(travelStyle) ? ACTIVE_EXTRA : 0);
        List<Slot> all = new ArrayList<>();
        for (CoursePlan.Day day : plan.days()) {
            if (day.isEmpty()) {
                continue;
            }
            List<Slot> restaurants = new ArrayList<>();
            List<Slot> attractions = new ArrayList<>();
            for (LocalDateTime[] gap : freeGaps(plan, day)) {
                List<LocalDateTime[]> rest = new ArrayList<>();
                LocalDateTime cursor = gap[0];
                for (LocalTime[] meal : props.parsedMealWindows()) {
                    LocalDateTime mealStart = max(cursor, day.date().atTime(meal[0]));
                    LocalDateTime mealEnd = min(gap[1], day.date().atTime(meal[1]));
                    if (ChronoUnit.MINUTES.between(mealStart, mealEnd) < props.mealMinutes()) {
                        continue;
                    }
                    rest.add(new LocalDateTime[]{cursor, mealStart});
                    restaurants.add(slot(plan, day, mealStart, PlaceType.RESTAURANT));
                    cursor = mealStart.plusMinutes(props.mealMinutes());
                }
                rest.add(new LocalDateTime[]{cursor, gap[1]});
                for (LocalDateTime[] part : rest) {
                    if (ChronoUnit.MINUTES.between(part[0], part[1]) >= props.minGapMinutes()) {
                        attractions.add(slot(plan, day, part[0], PlaceType.ATTRACTION));
                    }
                }
            }
            List<Slot> chosen = new ArrayList<>();
            for (Slot s : restaurants) {
                if (s != null && chosen.size() < maxPerDay) {
                    chosen.add(s);
                }
            }
            for (Slot s : mealsOnly ? List.<Slot>of() : attractions) {
                if (s != null && chosen.size() < maxPerDay) {
                    chosen.add(s);
                }
            }
            chosen.sort(Comparator.comparing(Slot::at));
            all.addAll(chosen);
        }
        return all;
    }

    /** 하루 일정 시간대에서 체험·입장권이 차지한 시간을 뺀 빈 시간 중 minGapMinutes 이상인 것. */
    private List<LocalDateTime[]> freeGaps(CoursePlan plan, CoursePlan.Day day) {
        LocalDateTime windowStart = day.date().atTime(props.dayStart());
        LocalDateTime windowEnd = day.date().atTime(props.dayEnd());
        List<LocalDateTime[]> gaps = new ArrayList<>();
        LocalDateTime cursor = max(windowStart, LocalDateTime.now(clock).truncatedTo(ChronoUnit.HOURS).plusHours(1));
        for (Product activity : day.activities()) {
            LocalDateTime start = plan.start(activity);
            LocalDateTime end = plan.end(activity);
            if (start.isAfter(cursor)) {
                gaps.add(new LocalDateTime[]{cursor, min(start, windowEnd)});
            }
            cursor = max(cursor, end);
        }
        if (windowEnd.isAfter(cursor)) {
            gaps.add(new LocalDateTime[]{cursor, windowEnd});
        }
        gaps.removeIf(g -> ChronoUnit.MINUTES.between(g[0], g[1]) < props.minGapMinutes());
        return gaps;
    }

    /** 기준 장소: 그 시각 직전에 끝난 일정, 없으면 전날 밤 숙소, 없으면 직후 일정, 없으면 그날 밤 숙소. */
    private Slot slot(CoursePlan plan, CoursePlan.Day day, LocalDateTime at, PlaceType type) {
        Product anchor = null;
        for (Product activity : day.activities()) {
            if (!plan.end(activity).isAfter(at)) {
                anchor = activity;
            }
        }
        if (anchor == null) {
            anchor = day.morningStay();
        }
        if (anchor == null) {
            anchor = day.activities().stream().filter(a -> !plan.start(a).isBefore(at)).findFirst().orElse(null);
        }
        if (anchor == null) {
            anchor = day.eveningStay();
        }
        return anchor == null ? null : new Slot(day.index(), at, type, anchor);
    }

    // ------------------------------------------------------------------
    // 장소 고르기
    // ------------------------------------------------------------------

    private List<Fill> assign(List<Slot> slots, Map<PlaceQuery, List<Place>> places, List<String> preferences) {
        List<Fill> fills = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Slot slot : slots) {
            Product anchor = slot.anchor();
            places.getOrDefault(query(slot), List.of()).stream()
                    .filter(p -> !used.contains(p.contentId()))
                    .filter(p -> !FACILITY.matcher(p.title()).find())
                    .filter(p -> distanceKm(anchor, p) <= props.radiusKm())
                    .min(Comparator.comparing((Place p) -> !matchesPreference(p, preferences))
                            .thenComparingDouble(p -> distanceKm(anchor, p)))
                    .ifPresent(p -> {
                        used.add(p.contentId());
                        fills.add(new Fill(p, slot.dayIndex(), slot.at()));
                    });
        }
        return fills;
    }

    private boolean matchesPreference(Place place, List<String> preferences) {
        return preferences.stream().anyMatch(pref -> preferenceTags.matches(pref, place.title()));
    }

    private static double distanceKm(Product anchor, Place place) {
        return Geo.haversineKm(anchor.getLat(), anchor.getLng(), place.lat(), place.lng());
    }

    private PlaceQuery query(Slot slot) {
        double scale = Math.pow(10, props.anchorPrecision());
        return new PlaceQuery(slot.type(),
                Math.round(slot.anchor().getLat() * scale) / scale,
                Math.round(slot.anchor().getLng() * scale) / scale);
    }

    private static LocalDateTime max(LocalDateTime a, LocalDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalDateTime min(LocalDateTime a, LocalDateTime b) {
        return a.isBefore(b) ? a : b;
    }

    // ------------------------------------------------------------------

    /** TourAPI 조회 단위이자 캐시 키. 좌표는 반올림해서 가까운 기준 장소끼리 결과를 같이 쓴다. */
    public record PlaceQuery(PlaceType type, double lat, double lng) {
    }

    record Slot(int dayIndex, LocalDateTime at, PlaceType type, Product anchor) {
    }

    /**
     * @param suggestedAt 이 장소에 들를 시각 (음식점은 식사 시간대 시작, 관광지는 빈 시간 시작)
     */
    public record Fill(Place place, int dayIndex, LocalDateTime suggestedAt) {
    }

    /**
     * @param failed TourAPI 호출이 실패해 채우기를 생략했는지 (응답의 fallback)
     */
    public record CourseFill(List<Fill> fills, boolean failed) {

        public static final CourseFill EMPTY = new CourseFill(List.of(), false);
    }

    public record Stats(int apiCalls, int cacheHits, int failures, long elapsedMs) {

        public static final Stats EMPTY = new Stats(0, 0, 0, 0);
    }

    public record Result(Map<String, CourseFill> fillByKey, Stats stats) {

        public CourseFill fillOf(CourseCandidate course) {
            return fillByKey.getOrDefault(course.key(), CourseFill.EMPTY);
        }
    }
}
