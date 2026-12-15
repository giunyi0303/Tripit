package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.condition.ProductType;
import com.tripit.region.RegionRegistry;
import com.tripit.region.RegionRegistry.RegionMention;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 규칙(정규식) 기반 조건 추출기. LLM이 타임아웃·오류·검증 실패일 때 대체로 쓰고,
 * 평가셋에서는 LLM 프롬프트와 비교하는 기준선(rule)으로 쓴다.
 * 확신할 수 없는 값은 추측하지 않고 null로 둔다 (프롬프트의 추출 원칙과 같음).
 */
@Component
public class RuleConditionParser implements ConditionParser {

    // ---------- 날짜 ----------
    private static final Pattern FULL_DATE = Pattern.compile("(\\d{4})\\s*년\\s*(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일");
    private static final Pattern MONTH_DAY = Pattern.compile("(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일");
    private static final Pattern SLASH_DATE = Pattern.compile("(?<![\\d/])(\\d{1,2})\\s*/\\s*(\\d{1,2})(?![\\d/])");
    /** "26일까지"처럼 월 없이 일만 쓴 경우. 앞에 나온 날짜의 월을 이어받는다. */
    private static final Pattern DAY_ONLY = Pattern.compile(
            "(?<![\\d월박])(?<!(?:앞뒤로?|전후로?|±)\\s?)(\\d{1,2})\\s*일(?!\\s*(?:동안|간|정도|이내|전|후))");
    /** "20일 둘이서"처럼 앞에 날짜가 없는 일자. "3일 여행", "앞뒤 2일"처럼 기간일 수 있는 표현은 뺀다. */
    private static final Pattern FIRST_DAY_ONLY = Pattern.compile(
            "(?<![\\d월박])(?<!(?:앞뒤로?|전후로?|±)\\s?)(\\d{1,2})\\s*일(?!\\s*(?:동안|간|정도|이내|전|후|뒤|여행|일정|코스|짜리))");
    private static final Pattern DAY_RANGE = Pattern.compile("(?<!\\d)(\\d{1,2})\\s*[~\\-]\\s*(\\d{1,2})\\s*일(?!\\s*(?:동안|간|정도|이내|전|후|뒤|여행|일정|코스|짜리))");
    private static final Pattern RELATIVE_DAY = Pattern.compile("오늘|내일\\s*모레|내일|모레|글피");
    private static final Pattern WEEKDAY = Pattern.compile("(다다음\\s*주|다음\\s*주|이번\\s*주|지난\\s*주|저번\\s*주|담주|차주)?\\s*(주말|[월화수목금토일]요일)");
    private static final Map<String, Integer> RELATIVE_OFFSETS = Map.of("오늘", 0, "내일", 1, "모레", 2, "글피", 3);
    private static final String WEEKDAY_CHARS = "월화수목금토일";

    // ---------- 숙박 일수 ----------
    private static final Pattern NIGHTS_DIGIT = Pattern.compile("(\\d+)\\s*박(?!\\s*(?:당|에\\s*\\d))");
    private static final Pattern NIGHTS_KOREAN = Pattern.compile("(?<![가-힣])([일이삼사오육])\\s*박\\s*[이삼사오육칠]\\s*일");
    private static final Pattern NIGHTS_BEFORE = Pattern.compile("(\\d+)?\\s*박\\s*$");
    private static final Pattern DAY_TRIP = Pattern.compile("당일\\s*치기|당일\\s*여행|당일로|당일에");

    // ---------- 인원 ----------
    private static final Pattern PEOPLE_AMBIGUOUS = Pattern.compile("(두세|서너|네다섯|대여섯|두셋|두\\s*세)\\s*명|\\d+\\s*[~\\-]\\s*\\d+\\s*명");
    private static final Pattern PEOPLE_COMPOSITION = Pattern.compile(
            "(성인|어른|대인|아이|아기|어린이|유아|아동|소아|청소년)\\s*(\\d+|한|두|세|네|다섯|여섯)\\s*명");
    private static final Pattern PEOPLE = Pattern.compile(
            "(\\d+)\\s*명(?!\\s*당)"
                    + "|(\\d+)\\s*인(?!\\s*당|분)"
                    + "|(?<![가-힣])(한|두|세|네|다섯|여섯|일곱|여덟|아홉|열)\\s*명(?!\\s*당)"
                    + "|(혼자|나홀로|혼행)"
                    + "|(단둘이|둘이서|둘이|커플|연인|부부)"
                    + "|(셋이서|셋이)"
                    + "|(넷이서|넷이)"
                    + "|(다섯이서|다섯이)");
    private static final Map<String, Integer> KOREAN_COUNT = Map.ofEntries(
            Map.entry("한", 1), Map.entry("두", 2), Map.entry("세", 3), Map.entry("네", 4), Map.entry("다섯", 5),
            Map.entry("여섯", 6), Map.entry("일곱", 7), Map.entry("여덟", 8), Map.entry("아홉", 9), Map.entry("열", 10));

    // ---------- 예산 ----------
    private static final Pattern MONEY_RANGE = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*만?\\s*원?\\s*[~\\-]\\s*(\\d+(?:\\.\\d+)?)\\s*만\\s*원?");
    private static final Pattern MONEY_MAN = Pattern.compile(
            "(?:(\\d+(?:\\.\\d+)?)|(?<![가-힣])([일이삼사오육칠팔구십백천]+))\\s*만(?:\\s*(\\d)\\s*천)?\\s*원?");
    private static final Pattern MONEY_WON = Pattern.compile("(\\d{1,3}(?:,\\d{3})+|\\d+)\\s*원");
    private static final Pattern MONEY_CHEON = Pattern.compile("(\\d+)\\s*천\\s*원");
    private static final Pattern PER_PERSON = Pattern.compile("(인당|명당|사람당|1인|한\\s*명에)\\s*$");
    private static final Pattern PER_NIGHT = Pattern.compile("(박당|하룻밤에|1박에|하룻밤\\s*당)\\s*$");
    private static final Pattern NO_UPPER_BOUND = Pattern.compile("^\\s*(이상|넘게|초과)");

    // ---------- 지역 ----------
    private static final Pattern ORIGIN_SUFFIX = Pattern.compile("^\\s*(에서|부터)?\\s*출발");
    private static final Pattern EXCLUDED_SUFFIX = Pattern.compile("^\\s*(은|는)?\\s*(말고|빼고|제외|싫|별로)");

    // ---------- 상품 유형, 유연성 ----------
    private static final Pattern ONLY_STAY = Pattern.compile("(숙소|숙박|호텔|펜션|리조트)\\s*만");
    private static final Pattern ONLY_ACTIVITY = Pattern.compile("(체험|액티비티)\\s*만");
    private static final Pattern ONLY_TICKET = Pattern.compile("(입장권|티켓)\\s*만");
    /** 숙소가 필요 없다는 말. "숙소는 빼고", "숙소는 이미 예약했어", "이미 호텔 잡았어" */
    private static final Pattern NO_STAY = Pattern.compile(
            "(숙소|숙박)\\s*(은|는)?\\s*(빼고|말고|없이|제외|필요\\s*없)"
                    + "|(?:숙소|숙박|호텔|펜션)\\s*(?:은|는)?\\s*(?:이미\\s*|벌써\\s*)?"
                    + "(?:예약\\s*했|예약\\s*해\\s*(?:놨|뒀)|잡았|잡아\\s*(?:놨|뒀)|구했|있어(?!야)|따로)"
                    + "|(?:이미|벌써)\\s*(?:숙소|숙박|호텔|펜션)\\s*(?:은|는|을|를)?\\s*(?:예약|잡|구)");
    /** 모든 밤에 숙소가 있어야 한다는 말. "숙소는 무조건 있어야 해", "매일 숙소 필요해", "숙소는 잠만 잘 수 있으면 돼" */
    private static final Pattern ALL_NIGHTS_STAY = Pattern.compile(
            "(?:숙소|숙박)\\s*(?:은|는|도)?\\s*(?:무조건|꼭|반드시)\\s*(?:있어야|필요|잡아|포함|넣어|있었으면)"
                    + "|(?:숙소|숙박)\\s*(?:은|는)?\\s*(?:필수|빠지면\\s*안|빼면\\s*안|매일|모든\\s*(?:밤|날))"
                    + "|(?:매일|모든)\\s*(?:밤\\s*)?(?:숙소|숙박)|잠만\\s*(?:잘|자면)");
    private static final Pattern FLEX_DIGIT = Pattern.compile("(?:앞뒤로?|전후로?|±)\\s*(\\d+)\\s*일");
    private static final Pattern FLEX_WORD = Pattern.compile("(?:앞뒤|전후)(?:로)?\\s*(하루|이틀|사흘)");
    private static final Pattern FLEX_LOOSE = Pattern.compile("날짜\\s*(?:는|가)?\\s*(?:조정|변경|유연|바꿔도)");

    // ---------- 희망사항 ----------
    /** "빡빡하지 않게"는 여유롭게다. 알차게보다 먼저 본다 */
    private static final Pattern RELAXED = Pattern.compile(
            "여유|느긋|천천히|쉬엄쉬엄|널널|빡빡하지\\s*않|무리하지\\s*않|무리\\s*없|이동\\s*(?:은|을|이)?\\s*(?:적|최소|짧|많지\\s*않|조금)|조금만\\s*움직");
    private static final Pattern PACKED = Pattern.compile("알차|알찬|빡빡하게|꽉\\s*(?:차|채)|부지런히|최대한\\s*많이|많이\\s*(?:보고|돌아|다니)");
    private static final Pattern FIXED_DATES_WISH = Pattern.compile(
            "날짜\\s*(?:는|가)?\\s*(?:고정|꼭|반드시|못\\s*바꿔|바꿀\\s*수\\s*없|변경\\s*(?:안|불가)|안\\s*돼)|그\\s*날(?:짜)?\\s*(?:만|에만)\\s*(?:가능|돼)");
    private static final Pattern FIXED_BUDGET_WISH = Pattern.compile(
            "예산\\s*(?:은|이)?\\s*(?:고정|꼭|반드시|빠듯|넘으면\\s*안|넘기면\\s*안|넘지\\s*않게|절대)|(?:넘으면|넘기면)\\s*안\\s*돼");
    private static final Pattern FIXED_REGION_WISH = Pattern.compile(
            "지역\\s*(?:은|이)?\\s*(?:고정|꼭|반드시)|다른\\s*(?:지역|데|곳)\\s*(?:은|는)?\\s*(?:싫|안\\s*돼|별로)");
    /**
     * 지금 엔진이 반영할 수 없는 희망사항. 알아들었지만 반영하지 못했다고 화면에 알린다.
     * 아이 동반과 실내는 매물 태그(아이랑, 실내)로, 부모님 동반과 가성비는 여행 스타일(휴양, 가성비)로 반영하므로 여기 없다.
     */
    private static final List<Map.Entry<Pattern, String>> UNSUPPORTED = List.of(
            Map.entry(Pattern.compile("반려|강아지|애견|댕댕|고양이|펫"), "반려동물 동반"),
            Map.entry(Pattern.compile("조용|한적|사람\\s*(?:없|적|많지\\s*않)|북적"), "한적한 곳"),
            Map.entry(Pattern.compile("유모차|휠체어|거동"), "이동 편의"),
            Map.entry(Pattern.compile("주차"), "주차"),
            Map.entry(Pattern.compile("사진|인스타|감성"), "사진 명소"));
    /** 여행 스타일. 여러 개를 말했으면 먼저 말한 것을 따른다 */
    private static final Map<String, Pattern> TRAVEL_STYLES = Map.of(
            CourseConditions.VALUE, Pattern.compile(
                    "가성비|최대한\\s*싸|싸게\\s*(?:다녀|갔다|가고|놀)|저렴하게|돈\\s*(?:을\\s*)?아끼|아껴서|알뜰|잠만\\s*(?:잘|자면)"),
            CourseConditions.REST, Pattern.compile(
                    "휴양|푹\\s*쉬|쉬러|쉬다\\s*오|부모님|어르신|할머니|할아버지|효도|호캉스"),
            CourseConditions.ACTIVE, Pattern.compile(
                    "액티비티|하루\\s*종일\\s*놀|체험\\s*(?:많|위주|가득)|신나게|활동적|많이\\s*놀|놀거리\\s*많"));

    private final RegionRegistry regionRegistry;
    private final PreferenceTagRegistry preferenceTags;

    public RuleConditionParser(RegionRegistry regionRegistry, PreferenceTagRegistry preferenceTags) {
        this.regionRegistry = regionRegistry;
        this.preferenceTags = preferenceTags;
    }

    @Override
    public ParseAttempt parse(String sentence, LocalDate today) {
        return ParseAttempt.success(parseConditions(sentence, today), null);
    }

    public CourseConditions parseConditions(String sentence, LocalDate today) {
        // "19~20일"은 "19일~20일"과 같게 읽는다
        String text = DAY_RANGE.matcher(normalize(sentence)).replaceAll("$1일~$2일");
        List<RegionMention> regionMentions = regionRegistry.findMentions(text);

        Integer nights = parseNights(text);
        LocalDate[] dates = parseDates(text, today, nights);
        LocalDate start = dates[0];
        LocalDate end = dates[1];
        Integer people = parsePeople(text);
        Integer effectiveNights = start != null && end != null
                ? Integer.valueOf((int) ChronoUnit.DAYS.between(start, end))
                : nights;
        Integer budget = parseBudget(text, people, effectiveNights);
        String region = parseRegion(text, regionMentions);
        List<ProductType> productTypes = parseProductTypes(text);
        String withoutRegions = blankOut(text, regionMentions);
        PreferenceTagRegistry.Split tastes = preferenceTags.split(withoutRegions);
        PreferenceTagRegistry.Activities activities = preferenceTags.readActivities(withoutRegions);
        int flexibleDays = parseFlexibleDays(text);
        List<String> avoid = new ArrayList<>(tastes.disliked());
        avoid.addAll(activities.disliked());

        return new CourseConditions(start, end, people, budget, region, productTypes, tastes.liked(), flexibleDays,
                avoid, parsePace(text), parseFixedFields(text), activities.required(), parseStayPolicy(text, productTypes),
                parseTravelStyle(text));
    }

    /** 여행 스타일. 말하지 않았으면 null(보통). */
    public static String parseTravelStyle(String text) {
        String found = null;
        int first = Integer.MAX_VALUE;
        for (String style : CourseConditions.TRAVEL_STYLES) {
            Matcher m = TRAVEL_STYLES.get(style).matcher(text);
            if (m.find() && m.start() < first) {
                first = m.start();
                found = style;
            }
        }
        return found;
    }

    /** 모든 밤에 숙소가 있어야 한다고 했으면 ALL_NIGHTS. 숙소를 뺀 조건이면 null. */
    public static String parseStayPolicy(String text, List<ProductType> productTypes) {
        boolean noStay = !productTypes.isEmpty() && !productTypes.contains(ProductType.STAY);
        return !noStay && ALL_NIGHTS_STAY.matcher(text).find() ? CourseConditions.ALL_NIGHTS : null;
    }

    /** 일정 밀도. 말하지 않았으면 null(보통). */
    public static String parsePace(String text) {
        if (RELAXED.matcher(text).find()) {
            return CourseConditions.RELAXED;
        }
        return PACKED.matcher(text).find() ? CourseConditions.PACKED : null;
    }

    /** "날짜는 고정이야"처럼 바꾸면 안 된다고 한 조건. */
    static List<String> parseFixedFields(String text) {
        List<String> fixed = new ArrayList<>();
        if (FIXED_DATES_WISH.matcher(text).find()) {
            fixed.add("dates");
        }
        if (FIXED_REGION_WISH.matcher(text).find()) {
            fixed.add("region");
        }
        if (FIXED_BUDGET_WISH.matcher(text).find()) {
            fixed.add("budget");
        }
        return fixed;
    }

    /** 알아들었지만 지금은 반영할 수 없는 희망사항 (화면 안내용). */
    public static List<String> unsupported(String sentence) {
        String text = normalize(sentence);
        return UNSUPPORTED.stream().filter(e -> e.getKey().matcher(text).find()).map(Map.Entry::getValue).toList();
    }

    public static String normalize(String sentence) {
        return Normalizer.normalize(sentence == null ? "" : sentence, Normalizer.Form.NFC)
                .replace('～', '~')
                .replace('〜', '~')
                // 10자리 이상은 int로 읽을 수 없고 여행 조건도 아니므로 값이 없는 것으로 본다
                .replaceAll("\\d{10,}", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    // =====================================================================
    // 날짜
    // =====================================================================

    private record DateMention(int start, int end, LocalDate date) {
    }

    static LocalDate[] parseDates(String text, LocalDate today, Integer nights) {
        List<DateMention> mentions = new ArrayList<>();
        boolean[] used = new boolean[text.length()];

        Matcher m = FULL_DATE.matcher(text);
        while (m.find()) {
            LocalDate d = safeDate(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            addMention(mentions, used, m, d);
        }
        m = MONTH_DAY.matcher(text);
        while (m.find()) {
            if (!isUsed(used, m.start(), m.end())) {
                addMention(mentions, used, m, nextOccurrence(today, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))));
            }
        }
        m = SLASH_DATE.matcher(text);
        while (m.find()) {
            if (!isUsed(used, m.start(), m.end())) {
                addMention(mentions, used, m, nextOccurrence(today, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))));
            }
        }
        m = RELATIVE_DAY.matcher(text);
        while (m.find()) {
            addMention(mentions, used, m, today.plusDays(m.group().endsWith("모레") ? 2 : RELATIVE_OFFSETS.get(m.group())));
        }
        addFirstDayOnly(mentions, used, text, today);
        m = WEEKDAY.matcher(text);
        while (m.find()) {
            // "1월 2일 토요일"처럼 날짜 바로 뒤의 요일은 설명일 뿐이라 건너뛴다
            if (isUsed(used, m.start(), m.end()) || followsDateMention(mentions, m.start())) {
                continue;
            }
            addMention(mentions, used, m, resolveWeekday(today, m.group(1), m.group(2)));
        }
        mentions.sort(Comparator.comparingInt(DateMention::start));

        // "12월 24일부터 26일까지": 월 없이 쓴 일자는 앞 날짜의 월을 이어받는다
        if (!mentions.isEmpty()) {
            m = DAY_ONLY.matcher(text);
            while (m.find()) {
                // "1박 2일"의 "2일"은 날짜가 아니라 기간
                if (isUsed(used, m.start(), m.end()) || isDuration(text, m)) {
                    continue;
                }
                DateMention previous = lastBefore(mentions, m.start());
                if (previous == null) {
                    continue;
                }
                int day = Integer.parseInt(m.group(1));
                LocalDate base = previous.date();
                LocalDate d = safeDate(base.getYear(), base.getMonthValue(), day);
                if (d != null && d.isBefore(base)) {
                    LocalDate nextMonth = base.plusMonths(1);
                    d = safeDate(nextMonth.getYear(), nextMonth.getMonthValue(), day);
                }
                addMention(mentions, used, m, d);
            }
            mentions.sort(Comparator.comparingInt(DateMention::start));
        }

        List<LocalDate> dates = mentions.stream()
                .map(DateMention::date)
                .filter(d -> d != null && !d.isBefore(today))
                .toList();
        if (dates.isEmpty()) {
            return new LocalDate[]{null, null};
        }
        LocalDate start = dates.get(0);
        LocalDate end = null;
        if (dates.size() >= 2 && !dates.get(1).isBefore(start)) {
            end = dates.get(1);
        } else if (nights != null) {
            end = start.plusDays(nights);
        }
        return new LocalDate[]{start, end};
    }

    /** 앞에 다른 날짜가 없으면 "20일"은 기준일을 포함해 다음으로 돌아오는 20일이다. */
    private static void addFirstDayOnly(List<DateMention> mentions, boolean[] used, String text, LocalDate today) {
        Matcher m = FIRST_DAY_ONLY.matcher(text);
        while (m.find()) {
            // "1박 2일"의 "2일"은 기간이다
            if (isUsed(used, m.start(), m.end()) || isDuration(text, m)) {
                continue;
            }
            if (lastBefore(mentions, m.start()) == null) {
                int day = Integer.parseInt(m.group(1));
                LocalDate month = day < today.getDayOfMonth() ? today.plusMonths(1) : today;
                addMention(mentions, used, m, safeDate(month.getYear(), month.getMonthValue(), day));
            }
            return;
        }
    }

    /** "1박 2일"의 "2일"은 기간이지만 "1박 26일"의 "26일"은 날짜다. */
    private static boolean isDuration(String text, Matcher day) {
        Matcher nights = NIGHTS_BEFORE.matcher(text.substring(0, day.start()));
        return nights.find() && (nights.group(1) == null
                || Integer.parseInt(day.group(1)) <= Long.parseLong(nights.group(1)) + 2);
    }

    private static void addMention(List<DateMention> mentions, boolean[] used, Matcher m, LocalDate date) {
        for (int i = m.start(); i < m.end(); i++) {
            used[i] = true;
        }
        mentions.add(new DateMention(m.start(), m.end(), date));
    }

    private static boolean isUsed(boolean[] used, int start, int end) {
        for (int i = start; i < end; i++) {
            if (used[i]) {
                return true;
            }
        }
        return false;
    }

    private static boolean followsDateMention(List<DateMention> mentions, int position) {
        return mentions.stream().anyMatch(d -> d.end() <= position && position - d.end() <= 2);
    }

    private static DateMention lastBefore(List<DateMention> mentions, int position) {
        DateMention last = null;
        for (DateMention d : mentions) {
            if (d.end() <= position && d.date() != null) {
                last = d;
            }
        }
        return last;
    }

    /** 연도 없이 월·일만 있으면 기준일을 포함해 다음으로 돌아오는 날짜. */
    private static LocalDate nextOccurrence(LocalDate today, int month, int day) {
        LocalDate d = safeDate(today.getYear(), month, day);
        if (d != null && d.isBefore(today)) {
            d = safeDate(today.getYear() + 1, month, day);
        }
        return d;
    }

    /** 한 주는 월요일에 시작. 접두어가 없으면 기준일 이후 가장 가까운 해당 요일(당일 포함). */
    private static LocalDate resolveWeekday(LocalDate today, String weekPrefix, String dayWord) {
        DayOfWeek target = "주말".equals(dayWord)
                ? DayOfWeek.SATURDAY
                : DayOfWeek.of(WEEKDAY_CHARS.indexOf(dayWord.charAt(0)) + 1);
        if (weekPrefix == null) {
            return today.with(TemporalAdjusters.nextOrSame(target));
        }
        String prefix = weekPrefix.replaceAll("\\s", "");
        int weeks = switch (prefix) {
            case "다음주", "담주", "차주" -> 1;
            case "다다음주" -> 2;
            // 지난 날짜가 되어 아래에서 걸러진다. 다가오는 요일로 바꿔 읽지 않는다
            case "지난주", "저번주" -> -1;
            default -> 0;
        };
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return monday.plusWeeks(weeks).plusDays(target.getValue() - 1L);
    }

    private static LocalDate safeDate(int year, int month, int day) {
        try {
            return LocalDate.of(year, month, day);
        } catch (DateTimeException e) {
            return null;
        }
    }

    static Integer parseNights(String text) {
        if (DAY_TRIP.matcher(text).find()) {
            return 0;
        }
        Matcher m = NIGHTS_DIGIT.matcher(text);
        if (m.find()) {
            return Integer.parseInt(m.group(1));
        }
        m = NIGHTS_KOREAN.matcher(text);
        if (m.find()) {
            return koreanNumber(m.group(1));
        }
        if (text.contains("하룻밤")) {
            return 1;
        }
        return null;
    }

    // =====================================================================
    // 인원
    // =====================================================================

    static Integer parsePeople(String text) {
        if (PEOPLE_AMBIGUOUS.matcher(text).find()) {
            return null;
        }
        Matcher composition = PEOPLE_COMPOSITION.matcher(text);
        int sum = 0;
        boolean composed = false;
        while (composition.find()) {
            Integer n = countValue(composition.group(2));
            if (n != null) {
                sum += n;
                composed = true;
            }
        }
        if (composed) {
            return sum;
        }

        record PeopleMention(int start, int count) {
        }
        List<PeopleMention> mentions = new ArrayList<>();
        Matcher m = PEOPLE.matcher(text);
        while (m.find()) {
            Integer count = null;
            if (m.group(1) != null) {
                count = Integer.parseInt(m.group(1));
            } else if (m.group(2) != null) {
                count = Integer.parseInt(m.group(2));
            } else if (m.group(3) != null) {
                count = KOREAN_COUNT.get(m.group(3));
            } else if (m.group(4) != null) {
                count = 1;
            } else if (m.group(5) != null) {
                count = 2;
            } else if (m.group(6) != null) {
                count = 3;
            } else if (m.group(7) != null) {
                count = 4;
            } else if (m.group(8) != null) {
                count = 5;
            }
            if (count != null) {
                mentions.add(new PeopleMention(m.start(), count));
            }
        }
        if (mentions.isEmpty()) {
            return null;
        }
        PeopleMention first = mentions.get(0);
        PeopleMention last = mentions.get(mentions.size() - 1);
        // "세 명, 아니 두 명": 정정 표현이 있으면 마지막 값
        if (mentions.size() > 1 && text.substring(first.start(), last.start()).contains("아니")) {
            return last.count();
        }
        return first.count();
    }

    private static Integer countValue(String token) {
        if (token.chars().allMatch(Character::isDigit)) {
            return Integer.parseInt(token);
        }
        return KOREAN_COUNT.get(token);
    }

    // =====================================================================
    // 예산 (총액, 원 단위)
    // =====================================================================

    private record MoneyMention(int start, int end, long amount) {
    }

    static Integer parseBudget(String text, Integer people, Integer nights) {
        List<MoneyMention> mentions = new ArrayList<>();
        boolean[] used = new boolean[text.length()];

        Matcher m = MONEY_RANGE.matcher(text);
        while (m.find()) {
            // 범위는 최대 총예산이므로 상한을 쓴다
            long upper = Math.round(Double.parseDouble(m.group(2)) * 10_000);
            addMoney(mentions, used, m, upper);
        }
        m = MONEY_MAN.matcher(text);
        while (m.find()) {
            if (isUsed(used, m.start(), m.end())) {
                continue;
            }
            Double base = m.group(1) != null ? Double.valueOf(m.group(1)) : toDouble(koreanNumber(m.group(2)));
            if (base == null) {
                continue;
            }
            long amount = Math.round(base * 10_000) + (m.group(3) != null ? Long.parseLong(m.group(3)) * 1_000 : 0);
            addMoney(mentions, used, m, amount);
        }
        m = MONEY_WON.matcher(text);
        while (m.find()) {
            if (!isUsed(used, m.start(), m.end())) {
                addMoney(mentions, used, m, Long.parseLong(m.group(1).replace(",", "")));
            }
        }
        m = MONEY_CHEON.matcher(text);
        while (m.find()) {
            if (!isUsed(used, m.start(), m.end())) {
                addMoney(mentions, used, m, Long.parseLong(m.group(1)) * 1_000);
            }
        }
        if (mentions.isEmpty()) {
            return null;
        }
        mentions.sort(Comparator.comparingInt(MoneyMention::start));
        MoneyMention money = mentions.get(0);

        if (NO_UPPER_BOUND.matcher(text.substring(money.end())).find()) {
            return null; // "20만 원 이상"은 상한을 알 수 없음
        }
        String before = text.substring(Math.max(0, money.start() - 8), money.start());
        long total = money.amount();
        if (PER_PERSON.matcher(before).find()) {
            if (people == null) {
                return null;
            }
            total *= people;
        }
        if (PER_NIGHT.matcher(before).find()) {
            if (nights == null || nights == 0) {
                return null;
            }
            total *= nights;
        }
        return total > 0 && total <= Integer.MAX_VALUE ? (int) total : null;
    }

    private static void addMoney(List<MoneyMention> mentions, boolean[] used, Matcher m, long amount) {
        for (int i = m.start(); i < m.end(); i++) {
            used[i] = true;
        }
        mentions.add(new MoneyMention(m.start(), m.end(), amount));
    }

    /** "삼십" → 30, "이십오" → 25, "백오십" → 150. 만 미만 단위만 처리한다. */
    static Integer koreanNumber(String s) {
        if (s == null || s.isEmpty()) {
            return null;
        }
        String digits = "영일이삼사오육칠팔구";
        int total = 0;
        int current = 0;
        for (char ch : s.toCharArray()) {
            int digit = digits.indexOf(ch);
            if (digit >= 0) {
                current = digit;
                continue;
            }
            int unit = switch (ch) {
                case '십' -> 10;
                case '백' -> 100;
                case '천' -> 1000;
                default -> -1;
            };
            if (unit < 0) {
                return null;
            }
            total += (current == 0 ? 1 : current) * unit;
            current = 0;
        }
        return total + current;
    }

    private static Double toDouble(Integer n) {
        return n == null ? null : n.doubleValue();
    }

    // =====================================================================
    // 지역, 상품 유형, 선호, 유연성
    // =====================================================================

    static String parseRegion(String text, List<RegionMention> mentions) {
        List<String> destinations = new ArrayList<>();
        for (int i = 0; i < mentions.size(); i++) {
            RegionMention mention = mentions.get(i);
            String after = text.substring(mention.end());
            boolean origin = ORIGIN_SUFFIX.matcher(after).find()
                    || (after.startsWith("에서") && i < mentions.size() - 1);
            boolean excluded = EXCLUDED_SUFFIX.matcher(after).find();
            if (!origin && !excluded && !destinations.contains(mention.code())) {
                destinations.add(mention.code());
            }
        }
        if (destinations.size() == 1) {
            return destinations.get(0);
        }
        // 0개면 지역 언급 없음, 2개 이상이면 하나로 확정할 수 없음. "어디든"도 null
        return null;
    }

    static List<ProductType> parseProductTypes(String text) {
        Set<ProductType> types = EnumSet.noneOf(ProductType.class);
        if (NO_STAY.matcher(text).find()) {
            return List.of(ProductType.EXPERIENCE, ProductType.TICKET);
        }
        if (ONLY_STAY.matcher(text).find()) {
            types.add(ProductType.STAY);
        }
        if (ONLY_ACTIVITY.matcher(text).find()) {
            types.add(ProductType.EXPERIENCE);
        }
        if (ONLY_TICKET.matcher(text).find()) {
            types.add(ProductType.TICKET);
        }
        return List.copyOf(types);
    }

    static int parseFlexibleDays(String text) {
        Matcher m = FLEX_DIGIT.matcher(text);
        if (m.find()) {
            return Math.min(7, Integer.parseInt(m.group(1)));
        }
        m = FLEX_WORD.matcher(text);
        if (m.find()) {
            return switch (m.group(1)) {
                case "이틀" -> 2;
                case "사흘" -> 3;
                default -> 1;
            };
        }
        return FLEX_LOOSE.matcher(text).find() ? 1 : 0;
    }

    /** 지역명 안의 글자가 선호 키워드로 잡히지 않게 지운다 ("부산에"의 "산에"). */
    static String blankOut(String text, List<RegionMention> mentions) {
        StringBuilder sb = new StringBuilder(text);
        for (RegionMention m : mentions) {
            for (int i = m.start(); i < m.end(); i++) {
                sb.setCharAt(i, ' ');
            }
        }
        return sb.toString();
    }
}
