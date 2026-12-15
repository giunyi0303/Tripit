package com.tripit.course.filler;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 빈 일정 채우기 규칙 (노션 14장).
 *
 * @param deadline 빈 일정 채우기 전체 시간 예산 (노션 11장: 1초)
 * @param minGapMinutes 이 시간 이상 비어 있어야 채운다 (2시간)
 * @param dayStart 하루 일정 시작 시각. 이 시각부터 첫 일정 전까지도 빈 시간으로 본다
 * @param dayEnd 하루 일정 끝 시각
 * @param mealWindows 이 시간대에 걸친 빈 시간은 음식점을 먼저 넣는다 ("HH:mm-HH:mm")
 * @param mealMinutes 식사로 잡는 시간. 빈 시간과 식사 시간대가 이만큼 겹쳐야 음식점을 넣는다
 * @param radiusKm 직전·직후 일정 장소에서 이 반경 안의 장소만
 * @param maxPerDay 하루 최대 장소 수
 * @param anchorPrecision TourAPI 결과 캐시 키의 좌표 반올림 자릿수. 2면 약 1km 단위
 */
@ConfigurationProperties("tripit.course.filler")
public record FillerProperties(Duration deadline, int minGapMinutes, LocalTime dayStart, LocalTime dayEnd,
                               List<String> mealWindows, int mealMinutes, double radiusKm, int maxPerDay,
                               int anchorPrecision) {

    public FillerProperties {
        deadline = deadline == null ? Duration.ofSeconds(1) : deadline;
        minGapMinutes = minGapMinutes <= 0 ? 120 : minGapMinutes;
        dayStart = dayStart == null ? LocalTime.of(9, 0) : dayStart;
        dayEnd = dayEnd == null ? LocalTime.of(21, 0) : dayEnd;
        mealWindows = mealWindows == null || mealWindows.isEmpty() ? List.of("11:30-13:30", "17:30-19:30") : List.copyOf(mealWindows);
        mealMinutes = mealMinutes <= 0 ? 60 : mealMinutes;
        radiusKm = radiusKm <= 0 ? 5 : radiusKm;
        maxPerDay = maxPerDay <= 0 ? 3 : maxPerDay;
        anchorPrecision = anchorPrecision <= 0 ? 2 : anchorPrecision;
    }

    public static FillerProperties defaults() {
        return new FillerProperties(null, 0, null, null, null, 0, 0, 0, 0);
    }

    public List<LocalTime[]> parsedMealWindows() {
        return mealWindows.stream().map(w -> {
            String[] parts = w.split("-");
            return new LocalTime[]{LocalTime.parse(parts[0].trim()), LocalTime.parse(parts[1].trim())};
        }).toList();
    }
}
