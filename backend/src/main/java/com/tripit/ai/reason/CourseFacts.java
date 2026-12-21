package com.tripit.ai.reason;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.condition.ProductType;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.CourseItemDto;
import com.tripit.course.dto.FillerDto;
import com.tripit.region.Region;
import com.tripit.region.RegionRegistry;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 추천 이유 생성에 LLM에게 주는 코스 데이터. 사실 대조도 이 값만 기준으로 한다.
 * LLM이 직접 계산하지 않도록 할인액·할인율은 서버가 미리 계산해 넣는다.
 *
 * @param people 정하지 않았으면 0이고 LLM에 넘기지 않는다
 * @param budget LLM에는 넘기지 않는다. 할인율을 예산과 비교한 틀린 문장을 쓰기 때문이다. 사실 대조에만 쓴다
 * @param preferences 사용자가 고른 선호 중 이 코스의 매물이나 장소에 있는 것. 없는 선호를 넘기면 LLM이 있는 것처럼 쓴다
 * @param unmatchedPreferences 사용자가 골랐지만 이 코스에 없는 선호. LLM에는 넘기지 않고, 이유 문장이 있는 것처럼 쓰는지 대조에만 쓴다
 */
public record CourseFacts(
        @JsonIgnore int rank,
        @JsonIgnore String regionCode,
        String region,
        LocalDate startDate,
        LocalDate endDate,
        int nights,
        int days,
        @JsonInclude(JsonInclude.Include.NON_DEFAULT) int people,
        @JsonIgnore int budget,
        int totalPrice,
        int totalOriginPrice,
        int savedAmount,
        int discountPercent,
        List<String> preferences,
        List<Item> items,
        List<Spot> fillers,
        @JsonIgnore List<String> unmatchedPreferences
) {

    public CourseFacts {
        unmatchedPreferences = unmatchedPreferences == null ? List.of() : List.copyOf(unmatchedPreferences);
    }

    public CourseFacts(int rank, String regionCode, String region, LocalDate startDate, LocalDate endDate, int nights, int days,
                       int people, int budget, int totalPrice, int totalOriginPrice, int savedAmount, int discountPercent,
                       List<String> preferences, List<Item> items, List<Spot> fillers) {
        this(rank, regionCode, region, startDate, endDate, nights, days, people, budget, totalPrice, totalOriginPrice,
                savedAmount, discountPercent, preferences, items, fillers, List.of());
    }

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public static CourseFacts of(CourseConditions conditions, CourseDto course, RegionRegistry regions,
                                 PreferenceTagRegistry preferenceTags) {
        int nights = (int) ChronoUnit.DAYS.between(course.startDate(), course.endDate());
        List<Item> items = course.items().stream().map(CourseFacts::item).toList();
        List<Spot> fillers = course.fillers().stream().map(CourseFacts::spot).toList();
        String regionName = regions.find(course.region()).map(Region::name).orElse(course.region());
        return new CourseFacts(
                course.rank(),
                course.region(),
                regionName,
                course.startDate(),
                course.endDate(),
                nights,
                nights + 1,
                conditions.people() == null ? 0 : conditions.people(),
                conditions.budget() == null ? 0 : conditions.budget(),
                course.totalPrice(),
                course.totalOriginPrice(),
                course.totalOriginPrice() - course.totalPrice(),
                percent(course.totalPrice(), course.totalOriginPrice()),
                conditions.preferences().stream().filter(tag -> contains(course, tag, preferenceTags)).toList(),
                items,
                fillers,
                conditions.preferences().stream().filter(tag -> !contains(course, tag, preferenceTags)).toList());
    }

    private static boolean contains(CourseDto course, String tag, PreferenceTagRegistry preferenceTags) {
        return course.items().stream().anyMatch(i -> i.tags().contains(tag) || preferenceTags.matches(tag, i.title()))
                || course.fillers().stream().anyMatch(f -> preferenceTags.matches(tag, f.title())
                        || "맛집".equals(tag) && "RESTAURANT".equals(f.contentType()));
    }

    private static Item item(CourseItemDto i) {
        return new Item(i.title(), typeName(i.type()), i.startAt().toLocalDate(), i.startAt().format(HH_MM),
                i.price(), i.originPrice(), percent(i.price(), i.originPrice()));
    }

    private static Spot spot(FillerDto f) {
        return new Spot(f.title(), "RESTAURANT".equals(f.contentType()) ? "음식점" : "관광지");
    }

    static int percent(int price, int originPrice) {
        return originPrice <= 0 ? 0 : (int) Math.round(100.0 * (originPrice - price) / originPrice);
    }

    private static String typeName(ProductType type) {
        return switch (type) {
            case STAY -> "숙박";
            case EXPERIENCE -> "체험";
            case TICKET -> "입장권";
        };
    }

    /** 숙박이면 date는 체크인 날짜 */
    public record Item(String title, String type, LocalDate date, String startTime, int price, int originPrice,
                       int discountPercent) {
    }

    public record Spot(String title, String type) {
    }
}
