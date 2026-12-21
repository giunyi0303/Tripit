package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;
import com.tripit.region.RegionRegistry;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 규칙 파서 결과를 LLM 확인 없이 써도 되는지 정한다 (ParseStrategy.RULE_FIRST).
 * 값이 다 채워져도 "친구 셋이랑 저까지 넷"처럼 잘못 읽을 수 있어, 뜻이 갈릴 단서가 하나라도 있으면 LLM에 맡긴다.
 */
@Component
public class RuleCertainty {

    /** 정정, 제외, 선택, 범위처럼 앞뒤를 함께 읽어야 하는 말. */
    private static final Pattern NEEDS_CONTEXT = Pattern.compile(
            "아니|말고|빼고|제외|없이|대신|또는|혹은|이나 |거나|이상|넘게|초과|미만|정도|쯤|포함|까지 해서|저까지|나까지|출발"
                    + "|가능하면|상관\\s*없|아무"
                    // 혼자 쓰는 돈인지 한 사람당 쓰는 돈인지 알 수 없다
                    + "|1\\s*인\\s*\\d");
    /**
     * 희망사항. 규칙 파서는 정해 둔 몇 가지 말만 읽으므로, 이런 말이 있으면 나머지를 놓쳤을 수 있어 LLM에 맡긴다.
     * "등산은 싫어"가 선호 산으로 들어가던 문제도 여기서 막는다.
     */
    private static final Pattern WISHES = Pattern.compile(
            "싫|질렸|질려|지겨|지겹|별로|피하|피해|위주|좋겠|선호|빼줘|없는\\s*(?:곳|데)|여유|느긋|천천히|알차|빡빡|고정|꼭|반드시"
                    // 꼭 할 것과 숙소 조건
                    + "|무조건|필수|빠지면|빼면|빼먹|예약|잡았|잡아\\s*놨|따로|매일|모든\\s*밤");
    private static final Pattern MONEY = Pattern.compile("(?:\\d[\\d,.]*|[일이삼사오육칠팔구십백]+)\\s*(?:만|천\\s*원|원)");
    private static final Pattern PEOPLE = Pattern.compile(
            "(\\d+)\\s*(?:명|인)(?!\\s*당)|(한|두|세|네|다섯|여섯)\\s*명(?!\\s*당)|(혼자|둘|셋|넷|다섯|커플|연인|부부)");
    /** "친구 2명이랑"은 나를 더해 3명이다. */
    private static final Pattern COMPANIONS = Pattern.compile("(?:명|둘|셋|넷)\\s*(?:이랑|이와|이하고|과|하고|랑|데리고|모시고)");
    private static final Map<String, Integer> COUNTS = Map.ofEntries(
            Map.entry("한", 1), Map.entry("혼자", 1), Map.entry("두", 2), Map.entry("둘", 2), Map.entry("커플", 2),
            Map.entry("연인", 2), Map.entry("부부", 2), Map.entry("세", 3), Map.entry("셋", 3), Map.entry("네", 4),
            Map.entry("넷", 4), Map.entry("다섯", 5), Map.entry("여섯", 6));

    private final RegionRegistry regions;
    private final ConditionValidator validator;

    public RuleCertainty(RegionRegistry regions, ConditionValidator validator) {
        this.regions = regions;
        this.validator = validator;
    }

    /** @param rule 같은 문장을 규칙 파서로 읽은 결과 */
    public boolean isCertain(String sentence, CourseConditions rule, LocalDate today) {
        return rule.missingFields().isEmpty()
                // 지역을 못 찾았으면 말하지 않은 것인지 모르는 이름인지 알 수 없다
                && rule.region() != null
                && regions.findMentions(sentence).stream().map(RegionRegistry.RegionMention::code).distinct().count() == 1
                && validator.validate(rule, today).isEmpty()
                && !NEEDS_CONTEXT.matcher(sentence).find()
                && !WISHES.matcher(sentence).find()
                && RuleConditionParser.unsupported(sentence).isEmpty()
                && RuleConditionParser.parseTravelStyle(RuleConditionParser.normalize(sentence)) == null
                && !COMPANIONS.matcher(sentence).find()
                && MONEY.matcher(sentence).results().count() == 1
                && peopleCounts(sentence).size() == 1;
    }

    private static Set<Integer> peopleCounts(String sentence) {
        Set<Integer> counts = new HashSet<>();
        Matcher m = PEOPLE.matcher(sentence);
        while (m.find()) {
            if (m.group(1) == null) {
                counts.add(COUNTS.get(m.group(2) == null ? m.group(3) : m.group(2)));
            } else if (m.group(1).length() <= 4) {
                counts.add(Integer.parseInt(m.group(1)));
            }
        }
        return counts;
    }
}
