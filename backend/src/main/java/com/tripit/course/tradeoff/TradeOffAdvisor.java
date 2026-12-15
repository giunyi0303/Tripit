package com.tripit.course.tradeoff;

import com.tripit.ai.parse.ConditionValidator;
import com.tripit.common.error.InvalidRequestException;
import com.tripit.condition.CourseConditions;
import com.tripit.course.CourseProperties;
import com.tripit.course.CourseRecommendService;
import com.tripit.course.dto.RecommendRequest;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.engine.CourseSelector;
import com.tripit.region.Region;
import com.tripit.region.RegionRegistry;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 코스가 3개보다 적게 나오면 조건을 하나씩 바꿔 보고, 코스가 더 나오는 대안을 알려 준다.
 * 자동 완화(날짜 ±1일 → 가까운 지역 → 예산 +10%)는 정해진 순서로 조건을 몰래 넓히지만, 여기서는 무엇을 양보하면
 * 무엇을 얻는지 사용자에게 보여 주고 고르게 한다. 사용자가 정하지 않은 조건과 고정한 조건(fixedFields)은 바꾸지 않는다.
 * LLM과 외부 API를 부르지 않고 조합 엔진만 다시 돌린다.
 */
@Slf4j
@Service
public class TradeOffAdvisor {

    /** 종류마다 가장 적게 바꾸는 것부터 확인하고, 코스가 늘어나는 첫 값에서 멈춘다. */
    private static final int[] DATE_SHIFTS = {1, -1, 2, -2, 3, -3};
    private static final double[] BUDGET_STEPS = {0.1, 0.2, 0.3, 0.5};
    private static final String[] DAYS = {"", "하루", "이틀", "사흘"};
    private static final int MAX_SUGGESTIONS = 3;
    /** 대안 확인에 쓰는 최대 시간. 넘으면 지금까지 찾은 것만 돌려준다. */
    private static final long TIME_LIMIT_MS = 3_000;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M/d");
    private static final Map<String, Integer> KIND_ORDER =
            Map.of("DATES", 0, "NIGHTS", 1, "REGION", 2, "BUDGET", 3, "PACE", 4, "AVOID", 5, "REQUIRED", 6, "STAY", 7);

    private final CourseRecommendService recommendService;
    private final CourseSelector selector;
    private final RegionRegistry regions;
    private final CourseProperties props;
    private final Clock clock;
    private final ConditionValidator validator;

    public TradeOffAdvisor(CourseRecommendService recommendService, CourseSelector selector, RegionRegistry regions,
                           CourseProperties props, Clock clock, ConditionValidator validator) {
        this.validator = validator;
        this.recommendService = recommendService;
        this.selector = selector;
        this.regions = regions;
        this.props = props;
        this.clock = clock;
    }

    private record Option(String kind, String label, CourseConditions conditions, Integer nights) {
    }

    private record Found(int courses, int lowestPrice) {
    }

    public TradeOffResponse suggest(RecommendRequest request, Long memberId) {
        long started = System.nanoTime();
        CourseConditions c = request.toConditions();
        List<String> errors = validator.validate(c, LocalDate.now(clock));
        if (!errors.isEmpty()) {
            throw new InvalidRequestException(String.join(", ", errors));
        }
        if (c.nothingChosen() && request.nights() == null) {
            return new TradeOffResponse(0, List.of(), 0);
        }
        Found current = run(c, request.nights(), memberId);
        int probes = 1;
        if (current.courses() >= props.courseCount()) {
            return new TradeOffResponse(current.courses(), List.of(), probes);
        }
        List<TradeOff> found = new ArrayList<>();
        Integer exact = c.budget() != null && !c.fixedFields().contains("budget")
                ? exactBudget(c, request.nights(), memberId, current.courses()) : null;
        probes += exact == null ? 0 : 1;
        for (List<Option> kind : options(c, request.nights(), exact)) {
            for (Option option : kind) {
                if (elapsedMs(started) > TIME_LIMIT_MS) {
                    break;
                }
                Found result = run(option.conditions(), option.nights(), memberId);
                probes++;
                if (result.courses() > current.courses()) {
                    found.add(new TradeOff(option.kind(), option.label(), requestOf(option), result.courses(), result.lowestPrice()));
                    break;
                }
            }
        }
        List<TradeOff> suggestions = found.stream()
                .sorted(Comparator.comparingInt(TradeOff::courseCount).reversed()
                        .thenComparing(t -> KIND_ORDER.getOrDefault(t.kind(), 9)))
                .limit(MAX_SUGGESTIONS)
                .toList();
        log.info("tradeoffs current={} probes={} found={} totalMs={}", current.courses(), probes, found.size(), elapsedMs(started));
        return new TradeOffResponse(current.courses(), suggestions, probes);
    }

    private Found run(CourseConditions c, Integer nights, Long memberId) {
        List<CourseCandidate> ranked = recommendService.probe(c, nights, memberId);
        List<CourseSelector.Selected> selected = selector.select(ranked, props.courseCount());
        int lowest = selected.stream().mapToInt(s -> s.course().metrics().totalPrice()).min().orElse(0);
        return new Found(selected.size(), lowest);
    }

    /**
     * 코스가 하나라도 더 나오는 가장 작은 예산. 예산을 빼고 찾은 코스들을 싼 것부터 넣어 보며, 고를 수 있는 코스가
     * 지금보다 많아지는 첫 금액을 천 원 단위로 올린다. 그런 금액이 없으면 null.
     */
    private Integer exactBudget(CourseConditions c, Integer nights, Long memberId, int current) {
        List<CourseCandidate> ranked = recommendService.probe(c.withBudget(null), nights, memberId);
        List<Integer> prices = ranked.stream().map(r -> r.metrics().totalPrice()).filter(p -> p > c.budget())
                .distinct().sorted().toList();
        for (int price : prices) {
            List<CourseCandidate> within = ranked.stream().filter(r -> r.metrics().totalPrice() <= price).toList();
            if (selector.select(within, props.courseCount()).size() > current) {
                return (int) (Math.ceil(price / 1_000.0) * 1_000);
            }
        }
        return null;
    }

    /** 바꿔 볼 조건을 종류별로, 적게 바꾸는 순서대로 만든다. 예산은 꼭 필요한 만큼(exact)을 먼저 본다. */
    private List<List<Option>> options(CourseConditions c, Integer nights, Integer exact) {
        List<List<Option>> kinds = new ArrayList<>();
        LocalDate today = LocalDate.now(clock);
        boolean datesSet = c.startDate() != null && c.endDate() != null;
        if (datesSet && !c.fixedFields().contains("dates")) {
            List<Option> shifts = new ArrayList<>();
            for (int shift : DATE_SHIFTS) {
                LocalDate start = c.startDate().plusDays(shift);
                if (!start.isBefore(today)) {
                    LocalDate end = c.endDate().plusDays(shift);
                    shifts.add(new Option("DATES", DAYS[Math.abs(shift)] + " " + (shift > 0 ? "늦추면" : "당기면")
                            + " (" + start.format(DAY) + (c.nights() > 0 ? "~" + end.format(DAY) : "") + ")",
                            c.withDates(start, end), nights));
                }
            }
            kinds.add(shifts);
            if (c.nights() > 0) {
                kinds.add(List.of(new Option("NIGHTS", "하루 짧게 " + (c.nights() == 1 ? "당일로" : (c.nights() - 1) + "박으로")
                        + " 다녀오면", c.withDates(c.startDate(), c.endDate().minusDays(1)), nights)));
            }
        }
        if (c.region() != null && !c.fixedFields().contains("region")) {
            kinds.add(regions.neighbors(c.region()).stream()
                    .map(code -> new Option("REGION", withRo(regionName(code)) + " 바꾸면", withRegion(c, code), nights))
                    .toList());
        }
        if (c.budget() != null && !c.fixedFields().contains("budget")) {
            List<Option> budgets = new ArrayList<>();
            if (exact != null) {
                budgets.add(new Option("BUDGET", "예산이 " + won(exact - c.budget()) + " 모자라요. " + won(exact)
                        + "으로 늘리면", c.withBudget(exact), nights));
            }
            for (double step : BUDGET_STEPS) {
                int raised = (int) (Math.ceil(c.budget() * (1 + step) / 10_000.0) * 10_000);
                if (exact != null && raised <= exact) {
                    continue;
                }
                budgets.add(new Option("BUDGET", "예산을 " + won(raised - c.budget()) + " 늘리면 (" + won(raised) + ")",
                        c.withBudget(raised), nights));
            }
            kinds.add(budgets);
        }
        if (c.pace() != null) {
            kinds.add(List.of(new Option("PACE", "일정을 '보통'으로 하면",
                    c.withWishes(c.avoid(), null, c.fixedFields()), nights)));
        }
        if (!c.avoid().isEmpty()) {
            kinds.add(List.of(new Option("AVOID", "'" + String.join(", ", c.avoid()) + " 빼고'를 풀면",
                    c.withWishes(List.of(), c.pace(), c.fixedFields()), nights)));
        }
        if (!c.requiredActivities().isEmpty()) {
            kinds.add(List.of(new Option("REQUIRED", "'" + String.join(", ", c.requiredActivities()) + " 꼭'을 풀면",
                    c.withMusts(List.of(), c.stayPolicy()), nights)));
        }
        if (c.stayPolicy() != null) {
            kinds.add(List.of(new Option("STAY", "숙소 없는 밤도 괜찮으면",
                    c.withMusts(c.requiredActivities(), null), nights)));
        }
        return kinds;
    }

    private static CourseConditions withRegion(CourseConditions c, String region) {
        return c.withRegion(region);
    }

    private static RecommendRequest requestOf(Option option) {
        CourseConditions c = option.conditions();
        return new RecommendRequest(c.startDate(), c.endDate(), option.nights(), c.people(), c.budget(), c.region(),
                c.productTypes(), c.preferences(), c.flexibleDays(), c.avoid(), c.pace(), c.fixedFields(),
                c.requiredActivities(), c.stayPolicy(), c.travelStyle());
    }

    private String regionName(String code) {
        return regions.find(code).map(Region::name).orElse(code);
    }

    /** "강원으로", "서울로": 받침이 없거나 ㄹ 받침이면 "로" */
    public static String withRo(String name) {
        char last = name.charAt(name.length() - 1);
        if (last < '가' || last > '힣') {
            return name + "(으)로";
        }
        int jong = (last - '가') % 28;
        return name + (jong == 0 || jong == 8 ? "로" : "으로");
    }

    private static String won(int amount) {
        return amount % 10_000 == 0 ? amount / 10_000 + "만 원" : String.format("%,d원", amount);
    }

    private static long elapsedMs(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }
}
