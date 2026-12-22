package com.tripit.ai.llm;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import com.tripit.ai.parse.RuleConditionEditor;
import com.tripit.ai.parse.RuleConditionParser;
import com.tripit.condition.CourseConditions;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 키가 없을 때 쓰는 가짜 LLM. parse 흐름, 추천 이유 흐름, 캐시, 로그, 장애 주입을 실제 키 없이 확인하기 위한 용도이며
 * 정확도 측정에는 의미가 없다.
 *
 * <ul>
 *   <li>PARSE: 규칙 파서 결과를 LLM 출력 형식(JSON)으로 돌려준다.</li>
 *   <li>EDIT: 규칙으로 고친 결과에서 달라진 필드만 돌려준다.</li>
 *   <li>REASON: 코스 데이터로 정해진 형식의 문장을 만든다. hallucination-rate만큼 금액을 일부러 틀리게 만든다.</li>
 * </ul>
 */
public class MockLlmClient implements LlmClient {

    public static final String MODEL = "mock";
    private static final Pattern BASE_DATE = Pattern.compile("기준일\\s*=\\s*(\\d{4}-\\d{2}-\\d{2})");

    private static final Pattern PREVIOUS = Pattern.compile("이전 조건\\s*=\\s*(\\{.*})");

    /** 이 필드가 프롬프트의 출력 형식에 있으면 희망사항까지 답한다 (parse_v3부터) */
    private static final Pattern QUANTITY = Pattern.compile("\\d+(박|일|인|명|매|회|시간)?");
    private static final Pattern TICKET_WORD = Pattern.compile(".*(입장권|이용권|체험권|숙박권|티켓)");
    private static final String WISH_FIELD = "\"avoid\"";
    /** 이 필드가 프롬프트의 출력 형식에 있으면 예산을 금액과 기준으로 나눠 답한다 (parse_v5) */
    private static final String BUDGET_AMOUNT_FIELD = "\"budgetAmount\"";
    private static final List<String> WISH_FIELDS =
            List.of("avoid", "pace", "fixedFields", "requiredActivities", "stayPolicy", "travelStyle");
    /** parse_v4부터 있는 필드. 프롬프트의 출력 형식에 없으면 빼고 답한다 */
    private static final List<String> MUST_FIELDS = List.of("requiredActivities", "stayPolicy", "travelStyle");

    private final RuleConditionParser ruleParser;
    private final RuleConditionEditor ruleEditor;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final LlmProperties.Mock props;
    private final RandomGenerator random;

    public MockLlmClient(RuleConditionParser ruleParser, RuleConditionEditor ruleEditor, ObjectMapper objectMapper, Clock clock, LlmProperties.Mock props,
                         RandomGenerator random) {
        this.ruleParser = ruleParser;
        this.ruleEditor = ruleEditor;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.props = props;
        this.random = random;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        long started = System.nanoTime();
        sleep(props.latency().toMillis());
        String content = switch (request.task()) {
            case PARSE -> conditions(request);
            case EDIT -> edit(request);
            case REASON -> reason(request.userMessage());
            case PLACE -> placeQuery(request.userMessage());
        };
        long latency = (System.nanoTime() - started) / 1_000_000;
        return new LlmResponse(content, MODEL, estimateTokens(request.systemPrompt()) + estimateTokens(request.userMessage()),
                estimateTokens(content), latency);
    }

    private String conditions(LlmRequest request) {
        CourseConditions conditions = ruleParser.parseConditions(request.userMessage(), baseDate(request.systemPrompt()));
        ObjectNode json = objectMapper.valueToTree(conditions);
        if (request.systemPrompt().contains(WISH_FIELD)) {
            // parse_v3부터는 희망사항 필드가 있다
            json.set("unsupported", objectMapper.valueToTree(RuleConditionParser.unsupported(request.userMessage())));
            MUST_FIELDS.stream().filter(field -> !request.systemPrompt().contains("\"" + field + "\"")).forEach(json::remove);
        } else {
            json.remove(WISH_FIELDS);
        }
        List<String> missing = conditions.missingFields();
        if (request.systemPrompt().contains(BUDGET_AMOUNT_FIELD)) {
            // parse_v5는 금액과 기준을 따로 받는다. 규칙 파서가 이미 총액으로 계산했으므로 기준은 비운다
            json.set("budgetAmount", json.remove("budget"));
            json.putArray("budgetUnits");
            missing = missing.stream().map(field -> "budget".equals(field) ? "budgetAmount" : field).toList();
        }
        json.set("missingFields", objectMapper.valueToTree(missing));
        return json.toString();
    }

    /** 상품명에서 수량·상품 종류 단어를 빼고 앞 두 단어를 검색어로 쓴다. 예: "강릉 바다 전망 호텔 1박" → "강릉 바다" */
    private String placeQuery(String title) {
        List<String> words = Arrays.stream(title.strip().split("\\s+"))
                .filter(word -> !word.isBlank() && !QUANTITY.matcher(word).matches() && !TICKET_WORD.matcher(word).matches())
                .limit(2)
                .toList();
        ObjectNode json = objectMapper.createObjectNode();
        if (words.isEmpty()) {
            json.putNull("query");
        } else {
            json.put("query", String.join(" ", words));
        }
        return json.toString();
    }

    /** 규칙으로 읽은 결과에서 이전 조건과 달라진 필드만 돌려준다. */
    private String edit(LlmRequest request) {
        Matcher m = PREVIOUS.matcher(request.systemPrompt());
        if (!m.find()) {
            return "{}";
        }
        ObjectNode previous = (ObjectNode) objectMapper.readTree(m.group(1));
        ObjectNode edited = objectMapper.valueToTree(ruleEditor.edit(request.userMessage(), baseDate(request.systemPrompt()),
                objectMapper.treeToValue(previous, CourseConditions.class)));
        edited.properties().removeIf(field -> field.getValue().equals(previous.get(field.getKey())));
        // 고치는 말의 출력 형식에는 희망사항 필드가 없다
        edited.remove(WISH_FIELDS);
        return edited.toString();
    }

    private String reason(String courseJson) {
        JsonNode course;
        try {
            course = objectMapper.readTree(courseJson);
        } catch (JacksonException e) {
            return "{\"reason\": \"\"}";
        }
        JsonNode items = course.path("items");
        String first = items.path(0).path("title").asString("상품");
        int nights = course.path("nights").asInt(0);
        int saved = course.path("savedAmount").asInt(0);
        if (random.nextDouble() < props.hallucinationRate()) {
            saved += 10_000; // 일부러 틀린 금액
        }
        String composition = items.size() > 1 ? "「" + first + "」 등 상품 " + items.size() + "개로 구성한"
                : "「" + first + "」 하나로 구성한";
        String length = nights == 0 ? "당일" : nights + "박 " + (nights + 1) + "일";
        String text = composition + " " + course.path("region").asString("") + " " + length + " 코스예요. "
                + "원가보다 " + won(saved) + "(" + course.path("discountPercent").asInt(0) + "%) 저렴해요.";
        ObjectNode out = objectMapper.createObjectNode();
        out.put("reason", text.replace("  ", " "));
        return out.toString();
    }

    private static String won(int amount) {
        return NumberFormat.getNumberInstance(Locale.KOREA).format(amount) + "원";
    }

    private LocalDate baseDate(String systemPrompt) {
        Matcher m = BASE_DATE.matcher(systemPrompt == null ? "" : systemPrompt);
        return m.find() ? LocalDate.parse(m.group(1)) : LocalDate.now(clock);
    }

    /** 대략적인 추정치 (한글 기준 글자 2개 ≈ 1토큰). */
    private static int estimateTokens(String s) {
        return s == null ? 0 : Math.max(1, s.length() / 2);
    }

    private static void sleep(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
