package com.tripit.ai.reason;

import com.tripit.region.RegionRegistry;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 추천 이유 문장 속 가격·날짜·상품명을 실제 코스 데이터와 대조한다 (노션 5장, 8장 "추천 이유 환각 검증").
 *
 * <table>
 *   <tr><th>대조 항목</th><th>허용 값</th></tr>
 *   <tr><td>금액 (14만 원, 140,000원, 5천 원)</td><td>상품 양도가·원가·할인액, 총액·총원가·총할인액, 예산, 남는 예산, 1인당 총액.
 *       "14만 원"처럼 반올림해 쓴 값은 같은 단위로 반올림해 비교</td></tr>
 *   <tr><td>할인율 (33%)</td><td>코스 전체·상품별 할인율, 예산 사용률. ±1%p</td></tr>
 *   <tr><td>날짜 (12월 26일, 12/26)</td><td>여행 시작일 ~ 종료일</td></tr>
 *   <tr><td>기간 (1박 2일, 당일)</td><td>코스 박 수·일수</td></tr>
 *   <tr><td>인원 (2명)</td><td>요청 인원</td></tr>
 *   <tr><td>상품명 (「…」)</td><td>코스의 양도 상품·채운 장소 이름</td></tr>
 *   <tr><td>지역명</td><td>코스 지역 (상품명 안의 지역명은 제외)</td></tr>
 *   <tr><td>총액 옆 금액 (총 14만 원, 합계 140,000원)</td><td>코스 총액·총원가만</td></tr>
 *   <tr><td>1인당 옆 금액 (1인당 7만 원)</td><td>총액 ÷ 인원만. 인원을 모르면 불일치</td></tr>
 *   <tr><td>고른 선호 (야경, 바다)</td><td>코스에 없는 선호를 있는 것처럼 쓰면 불일치. "야경은 없지만"처럼 없다고 쓰면 통과</td></tr>
 * </table>
 * 형식(빈 문장, 길이, 문장 수) 위반은 따로 모은다.
 */
@Component
public class ReasonFactChecker {

    private static final Pattern BRACKETED = Pattern.compile("「([^」]*)」");
    private static final Pattern MONEY_MAN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*만\\s*(?:(\\d+)\\s*천\\s*)?원");
    private static final Pattern MONEY_CHEON = Pattern.compile("(\\d+)\\s*천\\s*원");
    private static final Pattern MONEY_WON = Pattern.compile("(\\d{1,3}(?:,\\d{3})+|\\d+)\\s*원");
    /** int로 읽을 수 없는 길이. 코스 데이터에 이런 값은 없으므로 바로 불일치로 본다. */
    private static final Pattern TOO_LONG_NUMBER = Pattern.compile("\\d{10,}");
    private static final Pattern PERCENT = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:%|퍼센트|프로)");
    /** 할인율은 원가 대비 값이라 예산과 비교한 문장은 숫자가 맞아도 틀린 말이다. */
    private static final Pattern DISCOUNT_OF_BUDGET = Pattern.compile("예산[\\d,\\s만천원]{0,14}대비[^.]{0,8}\\d\\s*%[^.]{0,10}할인");
    private static final Pattern DATE_MONTH_DAY = Pattern.compile("(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일");
    private static final Pattern DATE_SLASH = Pattern.compile("(?<![\\d/])(\\d{1,2})/(\\d{1,2})(?![\\d/])");
    private static final Pattern NIGHTS = Pattern.compile("(\\d+)\\s*박(?:\\s*(\\d+)\\s*일)?");
    private static final Pattern DAY_TRIP = Pattern.compile("당일\\s*(?:코스|여행|치기)");
    private static final Pattern PEOPLE = Pattern.compile("(\\d+)\\s*명");
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?。](?=\\s|$)");
    private static final String RIGHT_BEFORE = "\\s*(?:은|는|이|가|으로|로|만)?\\s*(?:약|대략|딱)?\\s*$";
    /** 금액 바로 앞의 "총", "합계" */
    private static final Pattern TOTAL_BEFORE = Pattern.compile(
            "(?:총액|합계|총|모두\\s*합쳐|다\\s*합쳐|전부\\s*합쳐|코스\\s*(?:가격|금액))" + RIGHT_BEFORE);
    /** 금액 바로 앞의 "1인당", "한 사람당" */
    private static final Pattern PER_PERSON_BEFORE = Pattern.compile("(?:1\\s*인당|인당|한\\s*(?:사람|명)\\s*당|1\\s*명당)" + RIGHT_BEFORE);
    /** "총 7만 원 저렴"은 총액이 아니라 할인액이다 */
    private static final Pattern SAVING_AFTER = Pattern.compile("^\\s*(?:이나|이|을|를|만큼|정도)?\\s*(?:저렴|할인|아낀|아껴|절약|싸|덜)");
    /** "야경은 없지만", "바다 대신" */
    private static final Pattern NEGATED_AFTER = Pattern.compile("^[^.!?]{0,6}(?:없|빠|못|아니|대신|제외|말고)");

    private final RegionRegistry regions;
    private final ReasonProperties props;

    public ReasonFactChecker(RegionRegistry regions, ReasonProperties props) {
        this.regions = regions;
        this.props = props;
    }

    public Result check(String text, CourseFacts facts) {
        List<String> format = new ArrayList<>();
        List<String> mismatches = new ArrayList<>();
        if (text == null || text.isBlank()) {
            format.add("빈 문장");
            return new Result(format, mismatches);
        }
        if (text.length() > props.maxLength()) {
            format.add("길이 " + text.length() + "자 > " + props.maxLength() + "자");
        }
        int sentences = countSentences(text);
        if (sentences > props.maxSentences()) {
            format.add("문장 " + sentences + "개 > " + props.maxSentences() + "개");
        }

        Matcher bracket = BRACKETED.matcher(text);
        while (bracket.find()) {
            if (!knownName(bracket.group(1), facts)) {
                mismatches.add("상품명 「" + bracket.group(1) + "」");
            }
        }
        // 상품명 안의 숫자·지역명은 대조 대상이 아니다 (예: 「2인 패키지」, 「부산식 돼지국밥」)
        String plain = BRACKETED.matcher(text).replaceAll(" ");
        Matcher tooLong = TOO_LONG_NUMBER.matcher(plain);
        while (tooLong.find()) {
            mismatches.add("숫자 " + tooLong.group());
        }
        plain = tooLong.replaceAll(" ");

        checkMoney(plain, facts, mismatches);
        checkPercent(plain, facts, mismatches);
        checkDates(plain, facts, mismatches);
        checkLength(plain, facts, mismatches);
        checkPeople(plain, facts, mismatches);
        checkRegion(plain, facts, mismatches);
        checkPreferences(plain, facts, mismatches);
        return new Result(format, mismatches);
    }

    // ------------------------------------------------------------------

    private void checkMoney(String text, CourseFacts f, List<String> mismatches) {
        List<Long> allowed = allowedAmounts(f);
        boolean[] used = new boolean[text.length()];
        // {금액, 시작, 끝}
        List<long[]> amounts = new ArrayList<>();
        Matcher m = MONEY_MAN.matcher(text);
        while (m.find()) {
            long amount = Math.round(Double.parseDouble(m.group(1)) * 10_000)
                    + (m.group(2) != null ? Long.parseLong(m.group(2)) * 1_000 : 0);
            mark(used, m);
            amounts.add(new long[]{amount, m.start(), m.end()});
        }
        m = MONEY_CHEON.matcher(text);
        while (m.find()) {
            if (!isUsed(used, m)) {
                mark(used, m);
                amounts.add(new long[]{Long.parseLong(m.group(1)) * 1_000, m.start(), m.end()});
            }
        }
        m = MONEY_WON.matcher(text);
        while (m.find()) {
            if (!isUsed(used, m)) {
                mark(used, m);
                amounts.add(new long[]{Long.parseLong(m.group(1).replace(",", "")), m.start(), m.end()});
            }
        }
        for (long[] found : amounts) {
            long amount = found[0];
            String label = ReasonTemplate.won((int) Math.min(amount, Integer.MAX_VALUE));
            // 할인이 없는 코스에서 "0원 저렴"은 값이 맞아도 추천 이유가 되지 않는다
            if (amount == 0 || allowed.stream().noneMatch(fact -> sameAmount(amount, fact))) {
                mismatches.add("금액 " + label);
                continue;
            }
            // 어느 값과든 같아도, "총"이나 "1인당" 바로 옆이면 그 값이어야 한다 (총액 자리에 1인당 금액을 쓴 경우)
            String before = text.substring(Math.max(0, (int) found[1] - 14), (int) found[1]);
            before = before.substring(Math.max(Math.max(before.lastIndexOf('.'), before.lastIndexOf('!')), before.lastIndexOf('?')) + 1);
            String after = text.substring((int) found[2]);
            if (PER_PERSON_BEFORE.matcher(before).find()) {
                if (f.people() < 2 || !sameAmount(amount, Math.round((double) f.totalPrice() / f.people()))) {
                    mismatches.add("1인당 금액 " + label);
                }
            } else if (TOTAL_BEFORE.matcher(before).find() && !SAVING_AFTER.matcher(after).find()
                    && !sameAmount(amount, f.totalPrice()) && !sameAmount(amount, f.totalOriginPrice())) {
                mismatches.add("총액 " + label);
            }
        }
    }

    /** 고른 선호 중 코스에 없는 것을 있는 것처럼 쓰면 불일치. 한 글자 태그("산")는 다른 낱말에 흔히 들어 있어 보지 않는다. */
    private void checkPreferences(String text, CourseFacts f, List<String> mismatches) {
        for (String tag : f.unmatchedPreferences()) {
            if (tag.length() < 2) {
                continue;
            }
            for (int at = text.indexOf(tag); at >= 0; at = text.indexOf(tag, at + tag.length())) {
                if (!NEGATED_AFTER.matcher(text.substring(at + tag.length())).find()) {
                    mismatches.add("코스에 없는 선호 " + tag);
                    break;
                }
            }
        }
    }

    private static List<Long> allowedAmounts(CourseFacts f) {
        List<Long> allowed = new ArrayList<>();
        for (CourseFacts.Item item : f.items()) {
            allowed.add((long) item.price());
            allowed.add((long) item.originPrice());
            allowed.add((long) item.originPrice() - item.price());
        }
        allowed.add((long) f.totalPrice());
        allowed.add((long) f.totalOriginPrice());
        allowed.add((long) f.savedAmount());
        if (f.budget() > 0) {
            allowed.add((long) f.budget());
            if (f.budget() >= f.totalPrice()) {
                allowed.add((long) f.budget() - f.totalPrice());
            }
        }
        if (f.people() > 1) {
            allowed.add(Math.round((double) f.totalPrice() / f.people()));
        }
        return allowed;
    }

    /** 같은 금액이거나, 글에 쓴 단위(만 원, 천 원)로 반올림하면 같은 금액. */
    static boolean sameAmount(long written, long fact) {
        if (written == fact) {
            return true;
        }
        if (written % 10_000 == 0 && Math.round(fact / 10_000.0) * 10_000 == written) {
            return true;
        }
        return written % 1_000 == 0 && Math.round(fact / 1_000.0) * 1_000 == written;
    }

    private void checkPercent(String text, CourseFacts f, List<String> mismatches) {
        List<Double> allowed = new ArrayList<>();
        allowed.add(exactPercent(f.totalPrice(), f.totalOriginPrice()));
        for (CourseFacts.Item item : f.items()) {
            allowed.add(exactPercent(item.price(), item.originPrice()));
        }
        if (f.budget() > 0) {
            allowed.add(100.0 * f.totalPrice() / f.budget());
        }
        if (DISCOUNT_OF_BUDGET.matcher(text).find()) {
            mismatches.add("예산 대비 할인율");
        }
        Matcher m = PERCENT.matcher(text);
        while (m.find()) {
            double written = Double.parseDouble(m.group(1));
            if (written == 0 || allowed.stream().noneMatch(p -> Math.abs(p - written) <= 1.0)) {
                mismatches.add("할인율 " + m.group(1) + "%");
            }
        }
    }

    private static double exactPercent(int price, int originPrice) {
        return originPrice <= 0 ? 0 : 100.0 * (originPrice - price) / originPrice;
    }

    private void checkDates(String text, CourseFacts f, List<String> mismatches) {
        for (Pattern pattern : List.of(DATE_MONTH_DAY, DATE_SLASH)) {
            Matcher m = pattern.matcher(text);
            while (m.find()) {
                int month = Integer.parseInt(m.group(1));
                int day = Integer.parseInt(m.group(2));
                if (!withinTrip(month, day, f)) {
                    mismatches.add("날짜 " + month + "월 " + day + "일");
                }
            }
        }
    }

    private static boolean withinTrip(int month, int day, CourseFacts f) {
        for (int year : new int[]{f.startDate().getYear(), f.endDate().getYear()}) {
            try {
                LocalDate date = LocalDate.of(year, month, day);
                if (!date.isBefore(f.startDate()) && !date.isAfter(f.endDate())) {
                    return true;
                }
            } catch (DateTimeException ignored) {
                // 2월 30일 같은 날짜는 아래에서 불일치로 처리
            }
        }
        return false;
    }

    private void checkLength(String text, CourseFacts f, List<String> mismatches) {
        Matcher m = NIGHTS.matcher(text);
        while (m.find()) {
            int nights = Integer.parseInt(m.group(1));
            boolean daysWrong = m.group(2) != null && Integer.parseInt(m.group(2)) != f.days();
            if (nights != f.nights() || daysWrong) {
                mismatches.add("기간 " + m.group().replaceAll("\\s+", " "));
            }
        }
        if (f.nights() > 0 && DAY_TRIP.matcher(text).find()) {
            mismatches.add("기간 당일");
        }
    }

    private void checkPeople(String text, CourseFacts f, List<String> mismatches) {
        Matcher m = PEOPLE.matcher(text);
        while (m.find()) {
            if (Integer.parseInt(m.group(1)) != f.people()) {
                mismatches.add("인원 " + m.group(1) + "명");
            }
        }
    }

    private void checkRegion(String text, CourseFacts f, List<String> mismatches) {
        for (RegionRegistry.RegionMention mention : regions.findMentions(text)) {
            if (!mention.code().equals(f.regionCode())) {
                mismatches.add("지역 " + mention.alias());
            }
        }
    }

    // ------------------------------------------------------------------

    private static boolean knownName(String written, CourseFacts f) {
        String w = normalizeName(written);
        if (w.length() < 2) {
            return false;
        }
        List<String> names = new ArrayList<>();
        f.items().forEach(i -> names.add(i.title()));
        f.fillers().forEach(s -> names.add(s.title()));
        return names.stream().map(ReasonFactChecker::normalizeName)
                .anyMatch(name -> name.contains(w) || w.contains(name));
    }

    private static String normalizeName(String s) {
        return s.replace("(더미)", "").replaceAll("[\\s()\\[\\]]", "");
    }

    private static int countSentences(String text) {
        Matcher m = SENTENCE_END.matcher(text.trim());
        int count = 0;
        while (m.find()) {
            count++;
        }
        String trimmed = text.trim();
        boolean endsWithTerminator = !trimmed.isEmpty() && ".!?。".indexOf(trimmed.charAt(trimmed.length() - 1)) >= 0;
        return endsWithTerminator ? count : count + 1;
    }

    private static void mark(boolean[] used, Matcher m) {
        for (int i = m.start(); i < m.end(); i++) {
            used[i] = true;
        }
    }

    private static boolean isUsed(boolean[] used, Matcher m) {
        for (int i = m.start(); i < m.end(); i++) {
            if (used[i]) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param formatErrors 빈 문장, 길이·문장 수 초과
     * @param mismatches 코스 데이터와 다른 값 (환각)
     */
    public record Result(List<String> formatErrors, List<String> mismatches) {

        public boolean passed() {
            return formatErrors.isEmpty() && mismatches.isEmpty();
        }

        /** ai_call_logs.validation_error에 남길 요약. 사실 불일치가 있으면 FACT_MISMATCH가 앞선다. */
        public String summary() {
            if (!mismatches.isEmpty()) {
                return "FACT_MISMATCH: " + String.join("; ", mismatches);
            }
            return formatErrors.isEmpty() ? null : "FORMAT_INVALID: " + String.join("; ", formatErrors);
        }
    }
}
