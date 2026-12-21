package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.condition.ProductType;
import com.tripit.region.RegionRegistry;
import com.tripit.region.RegionRegistry.RegionMention;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 이미 정한 조건에 이어서 한 말("예산은 40만으로", "하루 더")을 규칙으로 읽어 언급한 필드만 바꾼다.
 * LLM이 실패했을 때 쓰고, 값을 읽는 규칙은 RuleConditionParser와 같다.
 */
@Component
public class RuleConditionEditor {

    private static final Pattern START_OVER = Pattern.compile("처음부터|새로\\s*(?:찾|짜|시작)|다\\s*지우");
    /** "예산 말고", "30만 원 말고"처럼 바꾸지 않을 것이나 버릴 값. */
    private static final Pattern REJECTED = Pattern.compile(
            "(?:\\d[\\d,.]*\\s*(?:만|천)\\s*원?|\\d+\\s*월\\s*\\d+\\s*일|[^\\s,]+)\\s*말고");
    private static final String DURATION = "(하루|이틀|사흘|나흘|일주일|한\\s*주|\\d+\\s*일|\\d+\\s*주일?)";
    private static final Pattern SHIFT = Pattern.compile(
            DURATION + "\\s*(?:씩|정도|만)?\\s*(?:뒤로|앞으로)?\\s*(미루|미뤄|미룰|늦추|늦춰|당기|당겨|당길|앞당)");
    private static final Pattern EXTEND = Pattern.compile(
            "(하루|이틀|사흘|한\\s*박|두\\s*박|\\d+\\s*박)\\s*(?:만|씩)?\\s*(더|늘려|늘리|추가|연장|줄여|줄이|덜)");
    private static final Pattern PEOPLE_DELTA = Pattern.compile(
            "(\\d+|한|두|세|네)\\s*명\\s*(?:이|은|만)?\\s*(더|추가|늘|빠|줄|못|덜)");
    private static final Pattern BUDGET_DELTA = Pattern.compile(
            "(\\d[\\d,.]*\\s*(?:만|천)\\s*원?)\\s*(?:만|정도)?\\s*(더|추가|올려|올리|늘려|늘리|줄여|줄이|깎|덜)");
    private static final Pattern DATE_UNTIL = Pattern.compile("일\\s*까지|요일\\s*까지");
    private static final String CHANGE = "\\s*(?:만|을|를|은|는|도)?\\s*(?:좀|다시)?\\s*(?:바꿔|바꿀|바꾸|변경|다시)";
    private static final Pattern CHANGE_DATES = Pattern.compile("(?:날짜|일정)" + CHANGE);
    private static final Pattern CHANGE_PEOPLE = Pattern.compile("(?:인원|사람\\s*수)" + CHANGE);
    private static final Pattern CHANGE_BUDGET = Pattern.compile("(?:예산|금액)" + CHANGE);
    private static final Pattern CHANGE_REGION = Pattern.compile("(?:지역|장소|여행지)" + CHANGE);
    private static final Pattern ANY_REGION = Pattern.compile("어디든|아무\\s*데나|지역\\s*(?:은|는)?\\s*상관");
    private static final Pattern DEPARTURE = Pattern.compile("출발|에서");
    private static final Pattern FIXED_DATES = Pattern.compile("날짜\\s*(?:는|은|가)?\\s*(?:고정|(?:조정|변경)\\s*(?:은|이)?\\s*(?:안|못|불가))");
    private static final Pattern REMOVED_PREFERENCE = Pattern.compile("[^\\s,]+\\s*(?:말고|빼)");
    private static final Map<String, Integer> COUNTS = Map.of("한", 1, "두", 2, "세", 3, "네", 4);
    private static final Map<String, Integer> DAYS =
            Map.of("하루", 1, "이틀", 2, "사흘", 3, "나흘", 4, "일주일", 7, "한주", 7, "한박", 1, "두박", 2);

    private final RuleConditionParser parser;
    private final RegionRegistry regions;
    private final PreferenceTagRegistry preferenceTags;
    private final ConditionValidator validator;

    public RuleConditionEditor(RuleConditionParser parser, RegionRegistry regions, PreferenceTagRegistry preferenceTags,
                               ConditionValidator validator) {
        this.parser = parser;
        this.regions = regions;
        this.preferenceTags = preferenceTags;
        this.validator = validator;
    }

    public CourseConditions edit(String sentence, LocalDate today, CourseConditions previous) {
        String text = RuleConditionParser.normalize(sentence);
        if (START_OVER.matcher(text).find()) {
            return parser.parseConditions(sentence, today);
        }
        String values = REJECTED.matcher(text).replaceAll(" ");

        LocalDate[] dates = dates(values, today, previous);
        CourseConditions moved = previous.withDates(dates[0], dates[1]);
        Integer people = people(values, previous.people());
        Tastes tastes = tastes(text, previous);
        String pace = RuleConditionParser.parsePace(text);
        String style = RuleConditionParser.parseTravelStyle(text);
        Set<String> fixed = new LinkedHashSet<>(previous.fixedFields());
        fixed.addAll(RuleConditionParser.parseFixedFields(text));
        List<ProductType> types = productTypes(text, previous.productTypes());
        String stayPolicy = RuleConditionParser.parseStayPolicy(text, List.of());
        if (stayPolicy != null && !types.isEmpty() && !types.contains(ProductType.STAY)) {
            // "숙소는 무조건 있어야 해"라고 다시 말했으면 숙소를 다시 넣는다
            Set<ProductType> withStay = new LinkedHashSet<>(types);
            withStay.add(ProductType.STAY);
            types = withStay.size() == ProductType.values().length ? List.of() : List.copyOf(withStay);
        }
        boolean noStay = !types.isEmpty() && !types.contains(ProductType.STAY);
        stayPolicy = noStay ? null : stayPolicy != null ? stayPolicy : previous.stayPolicy();
        CourseConditions edited = new CourseConditions(dates[0], dates[1], people,
                budget(values, people, moved.nights(), previous.budget()), region(text, previous.region()),
                types, tastes.preferences(),
                flexibleDays(values, previous.flexibleDays()),
                tastes.avoid(), pace == null ? previous.pace() : pace, List.copyOf(fixed), tastes.required(), stayPolicy,
                style == null ? previous.travelStyle() : style);
        return clearInvalid(edited, today);
    }

    private LocalDate[] dates(String text, LocalDate today, CourseConditions previous) {
        LocalDate start = previous.startDate();
        LocalDate end = previous.endDate();

        Matcher shift = SHIFT.matcher(text);
        if (shift.find()) {
            int days = days(shift.group(1)) * (shift.group(2).contains("당") ? -1 : 1);
            return new LocalDate[]{start == null ? null : start.plusDays(days), end == null ? null : end.plusDays(days)};
        }
        Matcher extend = EXTEND.matcher(text);
        if (extend.find()) {
            int days = days(extend.group(1)) * (extend.group(2).startsWith("줄") || extend.group(2).equals("덜") ? -1 : 1);
            return new LocalDate[]{start, end == null ? null : end.plusDays(days)};
        }

        Integer nights = RuleConditionParser.parseNights(text);
        LocalDate[] found = RuleConditionParser.parseDates(text, today, nights);
        if (found[0] == null) {
            if (nights != null) {
                return new LocalDate[]{start, start == null ? null : start.plusDays(nights)};
            }
            // 바꾸겠다고만 하고 새 날짜를 말하지 않았으면 비워서 다시 묻는다
            return CHANGE_DATES.matcher(text).find() ? new LocalDate[]{null, null} : new LocalDate[]{start, end};
        }
        if (found[1] != null) {
            return found;
        }
        if (start != null && DATE_UNTIL.matcher(text).find() && !found[0].isBefore(start)) {
            return new LocalDate[]{start, found[0]};
        }
        // 시작일만 말했으면 머무는 기간은 그대로 둔다
        Integer stay = previous.nights();
        return new LocalDate[]{found[0], stay == null ? null : found[0].plusDays(stay)};
    }

    private static Integer people(String text, Integer previous) {
        Matcher delta = PEOPLE_DELTA.matcher(text);
        if (delta.find()) {
            if (previous == null) {
                return null;
            }
            int count = COUNTS.containsKey(delta.group(1)) ? COUNTS.get(delta.group(1)) : number(delta.group(1));
            return Set.of("더", "추가", "늘").contains(delta.group(2)) ? previous + count : previous - count;
        }
        Integer found = RuleConditionParser.parsePeople(text);
        return found != null || CHANGE_PEOPLE.matcher(text).find() ? found : previous;
    }

    private static Integer budget(String text, Integer people, Integer nights, Integer previous) {
        Matcher delta = BUDGET_DELTA.matcher(text);
        if (delta.find()) {
            Integer amount = RuleConditionParser.parseBudget(delta.group(1), null, null);
            if (previous == null || amount == null) {
                return previous;
            }
            boolean less = delta.group(2).startsWith("줄") || delta.group(2).equals("깎") || delta.group(2).equals("덜");
            long total = (long) previous + (less ? -amount : amount);
            return total > 0 && total <= Integer.MAX_VALUE ? Integer.valueOf((int) total) : null;
        }
        Integer found = RuleConditionParser.parseBudget(text, people, nights);
        return found != null || CHANGE_BUDGET.matcher(text).find() ? found : previous;
    }

    private String region(String text, String previous) {
        List<RegionMention> mentions = regions.findMentions(text);
        String found = RuleConditionParser.parseRegion(text, mentions);
        if (found != null) {
            return found;
        }
        // "부산 말고 다른 데", "부산이나 제주", "어디든"은 한 곳으로 정할 수 없다
        boolean unclear = !mentions.isEmpty() && !DEPARTURE.matcher(text).find();
        return unclear || ANY_REGION.matcher(text).find() || CHANGE_REGION.matcher(text).find() ? null : previous;
    }

    private static List<ProductType> productTypes(String text, List<ProductType> previous) {
        List<ProductType> only = RuleConditionParser.parseProductTypes(text);
        if (!only.isEmpty() || previous.isEmpty()) {
            return only;
        }
        Set<ProductType> types = new LinkedHashSet<>(previous);
        addIfMentioned(types, ProductType.STAY, text, "(?:숙소|숙박|호텔|펜션)도");
        addIfMentioned(types, ProductType.EXPERIENCE, text, "(?:체험|액티비티)도");
        addIfMentioned(types, ProductType.TICKET, text, "(?:입장권|이용권|티켓)도");
        return types.size() == ProductType.values().length ? List.of() : List.copyOf(types);
    }

    private static void addIfMentioned(Set<ProductType> types, ProductType type, String text, String regex) {
        if (Pattern.compile(regex).matcher(text).find()) {
            types.add(type);
        }
    }

    private record Tastes(List<String> preferences, List<String> avoid, List<String> required) {
    }

    /**
     * 새로 말한 취향은 더하고, "바다 말고"처럼 빼라고 한 것은 선호에서 뺀다.
     * "바다는 질렸어"처럼 싫다고 한 것은 피할 취향에 넣고, 다시 좋다고 하면 피할 취향에서 뺀다.
     */
    private Tastes tastes(String text, CourseConditions previous) {
        String withoutRegions = RuleConditionParser.blankOut(text, regions.findMentions(text));
        PreferenceTagRegistry.Split split = preferenceTags.split(withoutRegions);
        Set<String> removed = new LinkedHashSet<>(split.disliked());
        REMOVED_PREFERENCE.matcher(withoutRegions).results()
                .forEach(m -> removed.addAll(preferenceTags.findTags(m.group())));
        Set<String> tags = new LinkedHashSet<>(previous.preferences());
        tags.addAll(split.liked());
        tags.removeAll(removed);
        PreferenceTagRegistry.Activities activities = preferenceTags.readActivities(withoutRegions);
        Set<String> avoid = new LinkedHashSet<>(previous.avoid());
        avoid.removeAll(split.liked());
        avoid.removeAll(activities.liked());
        avoid.removeAll(activities.required());
        avoid.addAll(split.disliked());
        avoid.addAll(activities.disliked());
        Set<String> required = new LinkedHashSet<>(previous.requiredActivities());
        required.addAll(activities.required());
        required.removeAll(activities.disliked());
        return new Tastes(new ArrayList<>(tags), new ArrayList<>(avoid), new ArrayList<>(required));
    }

    private static int flexibleDays(String text, int previous) {
        if (FIXED_DATES.matcher(text).find()) {
            return 0;
        }
        int found = RuleConditionParser.parseFlexibleDays(text);
        return found > 0 && !CHANGE_DATES.matcher(text).find() ? found : previous;
    }

    /** 바꾼 값이 허용 범위를 벗어나면 이전 값으로 되돌리지 않고 비워서 다시 묻는다. */
    private CourseConditions clearInvalid(CourseConditions c, LocalDate today) {
        Set<String> invalid = validator.invalidFields(c, today);
        if (invalid.isEmpty()) {
            return c;
        }
        boolean badDates = invalid.contains("startDate");
        boolean keepStart = !badDates || c.startDate() != null && !c.startDate().isBefore(today);
        return new CourseConditions(keepStart ? c.startDate() : null, badDates ? null : c.endDate(),
                invalid.contains("people") ? null : c.people(), invalid.contains("budget") ? null : c.budget(),
                invalid.contains("region") ? null : c.region(), c.productTypes(), c.preferences(),
                invalid.contains("flexibleDays") ? 0 : c.flexibleDays(),
                invalid.contains("avoid") ? List.of() : c.avoid(), c.pace(), c.fixedFields(),
                invalid.contains("requiredActivities") ? List.of() : c.requiredActivities(),
                invalid.contains("stayPolicy") ? null : c.stayPolicy(), invalid.contains("travelStyle") ? null : c.travelStyle());
    }

    private static int days(String token) {
        String t = token.replaceAll("\\s", "");
        if (DAYS.containsKey(t)) {
            return DAYS.get(t);
        }
        return number(t.replaceAll("\\D", "")) * (t.contains("주") ? 7 : 1);
    }

    /** 여행 조건에서 뜻이 있는 크기를 넘으면 넘침을 막으려고 큰 값으로 자른다. 이후 검증에서 걸린다. */
    private static int number(String digits) {
        return digits.length() > 4 ? 9_999 : Integer.parseInt(digits);
    }
}
