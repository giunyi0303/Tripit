package com.tripit.course.travel;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.course.CourseProperties;
import com.tripit.course.travel.ScheduleTravel.Stop;
import com.tripit.course.travel.ScheduleTravel.Travel;
import com.tripit.external.route.RouteClient;
import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** 화면에 보이는 순서대로 바로 앞 장소에서 걸리는 시간을 구하는지 확인한다. */
class ScheduleTravelTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);
    private static final int ROUTE_MINUTES = 29;

    private final AtomicInteger calls = new AtomicInteger();
    private final RouteClient route = new RouteClient() {
        @Override
        public boolean enabled() {
            return true;
        }

        @Override
        public int drivingMinutes(double fromLat, double fromLng, double toLat, double toLng) {
            calls.incrementAndGet();
            return ROUTE_MINUTES;
        }
    };
    private final ScheduleTravel travel = new ScheduleTravel(
            TestFixtures.travelTimes(route, CourseProperties.defaults()), VerifyProperties.defaults());

    private final Stop hotel = new Stop(1, 37.79, 128.91, true, DAY1, DAY1.plusDays(1));

    private static Stop activity(int dayNo, double lat) {
        return new Stop(dayNo, lat, 128.88, true, null, null);
    }

    @Test
    void 매물_사이는_경로_API_시간이다() {
        List<Travel> result = travel.fromPrevious(DAY1, List.of(activity(1, 37.70), activity(1, 37.75)), true);

        assertThat(result).containsExactly(new Travel(null, false), new Travel(ROUTE_MINUTES, false));
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void 다음_날_첫_장소는_전날_숙소에서_출발한다() {
        List<Travel> result = travel.fromPrevious(DAY1, List.of(hotel, Stop.place(1, 37.80, 128.91), activity(2, 37.75)), true);

        assertThat(result.get(2)).isEqualTo(new Travel(ROUTE_MINUTES, false));
    }

    @Test
    void 주변_장소가_낀_구간은_API를_부르지_않고_바로_앞_장소에서_추정한다() {
        // 숙소 → (다음 날) 음식점 → 체험. 음식점은 체험 바로 옆이라 숙소에서 걸리는 시간보다 훨씬 짧다
        List<Travel> result = travel.fromPrevious(DAY1,
                List.of(hotel, Stop.place(2, 37.70, 128.88), activity(2, 37.705)), true);

        assertThat(result.get(1).estimated()).isTrue();
        assertThat(result.get(2).estimated()).isTrue();
        assertThat(result.get(2).minutes()).isLessThan(result.get(1).minutes());
        assertThat(calls.get()).isZero();
    }

    @Test
    void 전날_숙박이_없거나_좌표가_없으면_비운다() {
        List<Travel> result = travel.fromPrevious(DAY1,
                List.of(activity(1, 37.70), activity(2, 37.75), Stop.place(2, null, null)), true);

        assertThat(result).extracting(Travel::minutes).containsOnlyNulls();
    }

    @Test
    void 연박이면_중간_날도_같은_숙소에서_출발하고_체크아웃한_뒤에는_비운다() {
        Stop twoNights = new Stop(1, 37.79, 128.91, true, DAY1, DAY1.plusDays(2));

        List<Travel> result = travel.fromPrevious(DAY1,
                List.of(twoNights, activity(2, 37.75), activity(3, 37.70), activity(4, 37.72)), true);

        assertThat(result).extracting(Travel::minutes).containsExactly(null, ROUTE_MINUTES, ROUTE_MINUTES, null);
    }

    @Test
    void API를_쓰지_않으면_매물_사이도_추정한다() {
        List<Travel> result = travel.fromPrevious(DAY1, List.of(activity(1, 37.70), activity(1, 37.75)), false);

        assertThat(result.get(1).estimated()).isTrue();
        assertThat(calls.get()).isZero();
    }

    @Test
    void 경로_API가_실패하면_추정한_시간을_보여준다() {
        RouteClient broken = new RouteClient() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public int drivingMinutes(double fromLat, double fromLng, double toLat, double toLng) {
                throw new IllegalStateException("경로 API 오류");
            }
        };
        ScheduleTravel failing = new ScheduleTravel(
                TestFixtures.travelTimes(broken, CourseProperties.defaults()), VerifyProperties.defaults());

        Travel result = failing.fromPrevious(DAY1, List.of(activity(1, 37.70), activity(1, 37.75)), true).get(1);

        assertThat(result.minutes()).isPositive();
        assertThat(result.estimated()).isTrue();
    }
}
