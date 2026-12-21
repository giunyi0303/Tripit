package com.tripit.course.filler;

import static com.tripit.support.TestFixtures.product;
import static com.tripit.support.TestFixtures.stay;
import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.condition.ProductType;
import com.tripit.course.CourseProperties;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.engine.CourseMetrics;
import com.tripit.course.engine.CourseScorer;
import com.tripit.course.product.Product;
import com.tripit.external.ExternalApiException;
import com.tripit.external.place.Place;
import com.tripit.external.place.PlaceClient;
import com.tripit.external.place.PlaceType;
import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 노션 14장 빈 일정 채우기 규칙.
 */
class ScheduleFillerTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);
    private static final LocalDate DAY2 = DAY1.plusDays(1);
    private static final double LAT = 37.75;
    private static final double LNG = 128.88;

    private final CourseProperties props = CourseProperties.defaults();
    private final CombinationEngine engine = new CombinationEngine(props, new CourseScorer(props.score()));

    private static CourseCandidate course(LocalDate start, LocalDate end, Product... products) {
        CourseMetrics metrics = new CourseMetrics(0, 0, 0, 0, 0, 1, 0, products.length, 0, null);
        return new CourseCandidate(start, end, List.of(products), metrics, 0.5);
    }

    private static Product activity(LocalDateTime start, LocalDateTime end) {
        return product(ProductType.EXPERIENCE, start, end, 30_000, 50_000, LAT, LNG);
    }

    /** 기준 좌표 근처(약 1km), 먼 곳(약 11km) 장소를 유형별로 돌려주는 가짜 TourAPI. */
    private static PlaceClient places(AtomicInteger calls) {
        return new PlaceClient() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public List<Place> nearby(double lat, double lng, int radiusMeters, PlaceType type) {
                calls.incrementAndGet();
                List<Place> list = new ArrayList<>();
                String prefix = type == PlaceType.RESTAURANT ? "식당" : "명소";
                for (int i = 1; i <= 5; i++) {
                    list.add(new Place(type.name() + i, type, prefix + i, LAT + 0.002 * i, LNG, null, null));
                }
                list.add(new Place(type.name() + "-far", type, prefix + " 먼 곳", LAT + 0.1, LNG, null, null));
                if (type == PlaceType.RESTAURANT) {
                    list.add(new Place("sea", type, "바다 횟집", LAT + 0.02, LNG, null, null)); // 약 2.2km, 선호 태그 일치
                }
                return list;
            }
        };
    }

    @Test
    void 점심_시간대에_걸친_2시간_이상_빈_시간에는_음식점을_넣는다() {
        // 09:00~10:00 체험, 14:00~16:00 체험 → 10:00~14:00 비어 있음 (점심 시간대와 겹침)
        CourseCandidate c = course(DAY1, DAY1,
                activity(DAY1.atTime(9, 0), DAY1.atTime(10, 0)),
                activity(DAY1.atTime(14, 0), DAY1.atTime(16, 0)));
        ScheduleFiller filler = TestFixtures.filler(places(new AtomicInteger()), engine);

        ScheduleFiller.CourseFill fill = filler.fillAll(List.of(c), List.of()).fillOf(c);

        assertThat(fill.failed()).isFalse();
        assertThat(fill.fills()).extracting(f -> f.place().type())
                .containsExactly(PlaceType.RESTAURANT, PlaceType.RESTAURANT, PlaceType.ATTRACTION);
        ScheduleFiller.Fill lunch = fill.fills().get(0);
        assertThat(lunch.suggestedAt()).isEqualTo(DAY1.atTime(11, 30));
        assertThat(lunch.place().contentId()).isEqualTo("RESTAURANT1"); // 가장 가까운 곳
        assertThat(fill.fills().get(1).suggestedAt()).isEqualTo(DAY1.atTime(17, 30)); // 16:00~21:00의 저녁
    }

    @Test
    void 두_시간보다_짧은_빈_시간은_채우지_않는다() {
        // 09:00~12:00, 13:30~21:00 체험 → 12:00~13:30 (90분)만 빔
        CourseCandidate c = course(DAY1, DAY1,
                activity(DAY1.atTime(9, 0), DAY1.atTime(12, 0)),
                activity(DAY1.atTime(13, 30), DAY1.atTime(21, 0)));
        ScheduleFiller filler = TestFixtures.filler(places(new AtomicInteger()), engine);

        assertThat(filler.fillAll(List.of(c), List.of()).fillOf(c).fills()).isEmpty();
    }

    @Test
    void 하루_최대_3곳이고_반경_밖이나_이미_쓴_장소는_고르지_않는다() {
        // 숙소만 있는 1박 2일: 이틀 모두 09:00~21:00이 통째로 빔
        CourseCandidate c = course(DAY1, DAY2, stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000));
        ScheduleFiller filler = TestFixtures.filler(places(new AtomicInteger()), engine);

        List<ScheduleFiller.Fill> fills = filler.fillAll(List.of(c), List.of()).fillOf(c).fills();

        assertThat(fills.stream().filter(f -> f.dayIndex() == 0)).hasSize(3);
        assertThat(fills.stream().filter(f -> f.dayIndex() == 1)).hasSize(3);
        assertThat(fills).extracting(f -> f.place().contentId()).doesNotHaveDuplicates()
                .noneMatch(id -> id.endsWith("-far"));
    }

    @Test
    void 휴양형은_식사만_채우고_액티비티형은_관광지를_더_채운다() {
        CourseCandidate c = course(DAY1, DAY2, stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 100_000, 150_000));
        ScheduleFiller filler = TestFixtures.filler(places(new AtomicInteger()), engine);

        List<ScheduleFiller.Fill> normal = filler.fillAll(List.of(c), List.of(), null).fillOf(c).fills();
        List<ScheduleFiller.Fill> rest = filler.fillAll(List.of(c), List.of(), "REST").fillOf(c).fills();
        List<ScheduleFiller.Fill> active = filler.fillAll(List.of(c), List.of(), "ACTIVE").fillOf(c).fills();

        assertThat(normal.stream().filter(f -> f.dayIndex() == 0)).hasSize(3);
        assertThat(rest.stream().filter(f -> f.dayIndex() == 0)).hasSize(2)
                .allMatch(f -> f.place().type() == PlaceType.RESTAURANT);
        assertThat(active.stream().filter(f -> f.dayIndex() == 0)).hasSize(5);
    }

    @Test
    void 오늘_출발하면_이미_지난_시간은_채우지_않는다() {
        CourseCandidate c = course(DAY1, DAY2, stay(DAY1.atTime(18, 0), DAY2.atTime(11, 0), 100_000, 150_000));

        List<ScheduleFiller.Fill> afternoon = TestFixtures.filler(places(new AtomicInteger()), engine, DAY1.atTime(14, 20))
                .fillAll(List.of(c), List.of()).fillOf(c).fills();
        List<ScheduleFiller.Fill> night = TestFixtures.filler(places(new AtomicInteger()), engine, DAY1.atTime(22, 0))
                .fillAll(List.of(c), List.of()).fillOf(c).fills();

        assertThat(afternoon).filteredOn(f -> f.dayIndex() == 0).isNotEmpty()
                .allSatisfy(f -> assertThat(f.suggestedAt()).isAfterOrEqualTo(DAY1.atTime(15, 0)));
        assertThat(night).isNotEmpty().allSatisfy(f -> assertThat(f.dayIndex()).isEqualTo(1));
    }

    @Test
    void 선호_태그와_맞는_장소를_먼저_고른다() {
        CourseCandidate c = course(DAY1, DAY1,
                activity(DAY1.atTime(9, 0), DAY1.atTime(10, 0)),
                activity(DAY1.atTime(14, 0), DAY1.atTime(21, 0)));
        ScheduleFiller filler = TestFixtures.filler(places(new AtomicInteger()), engine);

        List<ScheduleFiller.Fill> fills = filler.fillAll(List.of(c), List.of("바다")).fillOf(c).fills();

        assertThat(fills.get(0).place().title()).isEqualTo("바다 횟집");
    }

    @Test
    void 화장실이나_주차장은_더_가까워도_고르지_않는다() {
        PlaceClient client = new PlaceClient() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public List<Place> nearby(double lat, double lng, int radiusMeters, PlaceType type) {
                return List.of(new Place("wc" + type, type, "강문해변화장실", LAT, LNG, null, null),
                        new Place("park" + type, type, "경포 공영주차장", LAT, LNG, null, null),
                        new Place("sea" + type, type, "강문해변", LAT + 0.01, LNG, null, null));
            }
        };
        CourseCandidate c = course(DAY1, DAY1, activity(DAY1.atTime(9, 0), DAY1.atTime(10, 0)));

        assertThat(TestFixtures.filler(client, engine).fillAll(List.of(c), List.of()).fillOf(c).fills())
                .isNotEmpty().allSatisfy(f -> assertThat(f.place().title()).isEqualTo("강문해변"));
    }

    @Test
    void TourAPI가_실패하면_그_코스는_채우지_않고_failed() {
        PlaceClient failing = new PlaceClient() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public List<Place> nearby(double lat, double lng, int radiusMeters, PlaceType type) {
                throw new ExternalApiException(ExternalApiException.Kind.TIMEOUT, "타임아웃");
            }
        };
        CourseCandidate c = course(DAY1, DAY1, activity(DAY1.atTime(9, 0), DAY1.atTime(10, 0)));

        ScheduleFiller.Result result = TestFixtures.filler(failing, engine).fillAll(List.of(c), List.of());

        assertThat(result.fillOf(c).fills()).isEmpty();
        assertThat(result.fillOf(c).failed()).isTrue();
        assertThat(result.stats().failures()).isPositive();
    }

    @Test
    void 키가_없으면_호출하지_않고_빈_목록() {
        CourseCandidate c = course(DAY1, DAY1, activity(DAY1.atTime(9, 0), DAY1.atTime(10, 0)));

        ScheduleFiller.Result result = TestFixtures.filler(TestFixtures.NO_PLACE_API, engine).fillAll(List.of(c), List.of());

        assertThat(result.fillOf(c)).isEqualTo(ScheduleFiller.CourseFill.EMPTY);
    }

    @Test
    void 같은_기준_좌표의_조회는_캐시해서_한_번만_부른다() {
        AtomicInteger calls = new AtomicInteger();
        ScheduleFiller filler = TestFixtures.filler(places(calls), engine);
        CourseCandidate a = course(DAY1, DAY1, activity(DAY1.atTime(9, 0), DAY1.atTime(10, 0)));
        CourseCandidate b = course(DAY1, DAY1, activity(DAY1.atTime(9, 0), DAY1.atTime(10, 30)));

        filler.fillAll(List.of(a), List.of());
        int afterFirst = calls.get();
        ScheduleFiller.Result second = filler.fillAll(List.of(b), List.of());

        assertThat(afterFirst).isEqualTo(2); // 음식점, 관광지
        assertThat(calls.get()).isEqualTo(afterFirst);
        assertThat(second.stats().cacheHits()).isEqualTo(2);
    }
}
