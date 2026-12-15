package com.tripit.course.travel;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 화면에 보여줄 이동시간. 일정 순서대로 바로 앞 장소에서 걸리는 시간을 구한다.
 *
 * <p>양도 매물 사이는 카카오모빌리티 결과를 쓰고, 주변 장소가 낀 구간은 직선거리로 추정한다.
 * 주변 장소까지 경로 API로 구하면 호출이 크게 늘기 때문이다.
 */
@Component
public class ScheduleTravel {

    private final TravelTimeService travelTimes;
    private final VerifyProperties props;

    public ScheduleTravel(TravelTimeService travelTimes, VerifyProperties props) {
        this.travelTimes = travelTimes;
        this.props = props;
    }

    /**
     * @param startDate 여행 첫날
     * @param stops 날짜와 순번으로 정렬한 일정
     * @param allowApi false면 캐시에 없는 구간을 경로 API로 부르지 않고 추정한다
     * @return stops와 같은 순서의 이동시간
     */
    public List<Travel> fromPrevious(LocalDate startDate, List<Stop> stops, boolean allowApi) {
        List<Stop> previous = new ArrayList<>();
        List<TravelTimeService.LegKey> productLegs = new ArrayList<>();
        for (int i = 0; i < stops.size(); i++) {
            Stop stop = stops.get(i);
            boolean firstOfDay = i == 0 || stops.get(i - 1).dayNo() != stop.dayNo();
            Stop from = firstOfDay ? lastNightStay(startDate.plusDays(stop.dayNo() - 1L), stops) : stops.get(i - 1);
            previous.add(from);
            if (measurable(from, stop) && from.product() && stop.product()) {
                productLegs.add(key(from, stop));
            }
        }
        Map<TravelTimeService.LegKey, TravelTimeService.LegTime> times =
                travelTimes.lookup(productLegs, props.deadline(), allowApi).times();

        List<Travel> result = new ArrayList<>();
        for (int i = 0; i < stops.size(); i++) {
            Stop from = previous.get(i);
            Stop to = stops.get(i);
            if (!measurable(from, to)) {
                result.add(Travel.NONE);
            } else if (from.product() && to.product()) {
                TravelTimeService.LegTime time = times.get(key(from, to));
                result.add(new Travel(time.minutes(), !time.source().real()));
            } else {
                result.add(new Travel(travelTimes.estimate(key(from, to)), true));
            }
        }
        return result;
    }

    /** 전날 밤을 묵은 숙소. 없으면 어디서 출발하는지 알 수 없다. */
    private static Stop lastNightStay(LocalDate date, List<Stop> stops) {
        return stops.stream()
                .filter(s -> s.checkIn() != null && s.checkIn().isBefore(date) && !s.checkOut().isBefore(date))
                .findFirst()
                .orElse(null);
    }

    private static boolean measurable(Stop from, Stop to) {
        return from != null && from.lat() != null && from.lng() != null && to.lat() != null && to.lng() != null;
    }

    private TravelTimeService.LegKey key(Stop from, Stop to) {
        return travelTimes.key(from.lat(), from.lng(), to.lat(), to.lng());
    }

    /**
     * @param product 양도 매물이면 true, 주변 장소면 false
     * @param checkIn 숙박 매물의 체크인 날짜. 숙박이 아니면 null
     * @param checkOut 숙박 매물의 체크아웃 날짜. 숙박이 아니면 null
     */
    public record Stop(int dayNo, Double lat, Double lng, boolean product, LocalDate checkIn, LocalDate checkOut) {

        public static Stop place(int dayNo, Double lat, Double lng) {
            return new Stop(dayNo, lat, lng, false, null, null);
        }
    }

    /**
     * @param minutes 바로 앞 장소에서 걸리는 시간(분). 출발지를 알 수 없으면 null
     * @param estimated 직선거리로 추정한 값인지
     */
    public record Travel(Integer minutes, boolean estimated) {

        static final Travel NONE = new Travel(null, false);
    }
}
