package com.tripit.ai.parse;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import com.tripit.ai.llm.LlmClient;
import com.tripit.ai.llm.LlmException;
import com.tripit.ai.llm.LlmJson;
import com.tripit.ai.llm.LlmRequest;
import com.tripit.ai.llm.LlmResponse;
import com.tripit.ai.llm.LlmTask;
import com.tripit.ai.prompt.PromptRegistry;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.region.RegionRegistry;
import java.lang.reflect.RecordComponent;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * LLM으로 조건을 추출한다. 호출 실패, JSON 파싱 실패, 스키마 위반, 업무 규칙 위반을 모두 실패로 돌려주고
 * 예외를 던지지 않는다. 폴백 여부는 호출하는 쪽(ConditionParseService)이 정한다.
 */
@Component
public class LlmConditionParser implements ConditionParser {

    private static final List<String> CONDITION_FIELDS = Arrays.stream(CourseConditions.class.getRecordComponents())
            .map(RecordComponent::getName).toList();

    private final LlmClient llmClient;
    private final PromptRegistry promptRegistry;
    private final RegionRegistry regionRegistry;
    private final PreferenceTagRegistry preferenceTags;
    private final ConditionSchemaValidator schemaValidator;
    private final ConditionSchemaValidator editSchemaValidator = ConditionSchemaValidator.forEdit();
    private final ConditionSchemaValidator wishSchemaValidator = ConditionSchemaValidator.forWishes();
    private final ConditionSchemaValidator mustSchemaValidator = ConditionSchemaValidator.forMusts();
    private final ConditionSchemaValidator budgetSchemaValidator = ConditionSchemaValidator.forBudgetUnits();
    private final ConditionValidator conditionValidator;
    private final ObjectMapper objectMapper;
    private final ParseProperties props;

    public LlmConditionParser(LlmClient llmClient, PromptRegistry promptRegistry, RegionRegistry regionRegistry,
                              PreferenceTagRegistry preferenceTags, ConditionSchemaValidator schemaValidator,
                              ConditionValidator conditionValidator, ObjectMapper objectMapper, ParseProperties props) {
        this.llmClient = llmClient;
        this.promptRegistry = promptRegistry;
        this.regionRegistry = regionRegistry;
        this.preferenceTags = preferenceTags;
        this.schemaValidator = schemaValidator;
        this.conditionValidator = conditionValidator;
        this.objectMapper = objectMapper;
        this.props = props;
    }

    @Override
    public ParseAttempt parse(String sentence, LocalDate today) {
        return parse(sentence, today, props.promptVersion());
    }

    public ParseAttempt parse(String sentence, LocalDate today, String promptVersion) {
        return parse(sentence, today, promptVersion, null);
    }

    /** @param previous 이어서 고칠 이전 조건. 새 문장이면 null */
    public ParseAttempt parse(String sentence, LocalDate today, String promptVersion, CourseConditions previous) {
        return call(request(sentence, today, promptVersion, previous), today, previous, schemaFor(promptVersion, previous));
    }

    public List<ParseAttempt> parseWithRetry(String sentence, LocalDate today, String promptVersion) {
        return parseWithRetry(sentence, today, promptVersion, null);
    }

    /**
     * 답이 검증에 걸리면 걸린 이유를 알려 주고 한 번만 다시 요청한다. 두 번을 합쳐 제한 시간을 넘지 않는다.
     *
     * @param previous 이어서 고칠 이전 조건. 새 문장이면 null
     * @return 시도한 순서대로 1개 또는 2개. 마지막이 최종 결과다
     */
    public List<ParseAttempt> parseWithRetry(String sentence, LocalDate today, String promptVersion,
                                             CourseConditions previous) {
        long started = System.nanoTime();
        LlmRequest request = request(sentence, today, promptVersion, previous);
        ConditionSchemaValidator schema = schemaFor(promptVersion, previous);
        ParseAttempt first = call(request, today, previous, schema);
        Duration remaining = props.timeout().minusNanos(System.nanoTime() - started);
        if (!first.rejected() || remaining.compareTo(props.retryMinTime()) < 0) {
            return List.of(first);
        }
        // LLM 클라이언트가 제한 시간별로 연결 설정을 만들어 두므로 0.1초 단위로 맞춰 종류를 줄인다
        Duration timeout = Duration.ofMillis(remaining.toMillis() / 100 * 100);
        return List.of(first, call(correction(request, first, timeout), today, previous, schema));
    }

    /** 고치는 말의 출력 형식에는 희망사항 칸이 없어서 이전 조건에서도 뺀다. 희망사항은 규칙 편집기가 이어받는다. */
    private String previousJson(CourseConditions previous) {
        ObjectNode json = objectMapper.valueToTree(previous);
        json.remove(List.of("avoid", "pace", "fixedFields", "requiredActivities", "stayPolicy", "travelStyle"));
        return json.toString();
    }

    /**
     * 고치는 말은 바꿀 필드만 받는다. parse_v3부터는 희망사항 필드가, parse_v4부터는 꼭 할 활동과 숙소 조건이
     * 있는 스키마를 쓴다. parse_v5는 parse_v3에서 예산만 금액과 기준으로 나눈 것이라 꼭 할 활동 칸이 없다.
     */
    private ConditionSchemaValidator schemaFor(String promptVersion, CourseConditions previous) {
        if (previous != null) {
            return editSchemaValidator;
        }
        int version = promptVersion.matches("parse_v\\d+") ? Integer.parseInt(promptVersion.substring(7)) : 0;
        if (version == 5) {
            return budgetSchemaValidator;
        }
        return version >= 4 ? mustSchemaValidator : version >= 3 ? wishSchemaValidator : schemaValidator;
    }

    private LlmRequest correction(LlmRequest request, ParseAttempt failed, Duration timeout) {
        String errors = failed.errorType() == ParseAttempt.ErrorType.INVALID_JSON
                ? "JSON 객체로 읽을 수 없음" : failed.errorDetail();
        String feedback = promptRegistry.render(props.retryPromptVersion(), Map.of("errors", errors));
        return new LlmRequest(request.task(), request.systemPrompt(), request.userMessage(), request.maxOutputTokens(),
                timeout, request.jsonMode(), new LlmRequest.Correction(failed.rawOutput(), feedback));
    }

    private LlmRequest request(String sentence, LocalDate today, String promptVersion, CourseConditions previous) {
        String systemPrompt = promptRegistry.render(promptVersion, Map.of(
                "today", previous == null ? today.toString()
                        : today + "(" + today.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + ")",
                "previousConditions", previous == null ? "" : previousJson(previous),
                "regionCodes", regionRegistry.toPromptText(),
                "preferenceTags", preferenceTags.toPromptText(),
                "activities", preferenceTags.activitiesPromptText(),
                "jsonSchema", schemaFor(promptVersion, previous).schemaText()));
        return new LlmRequest(previous == null ? LlmTask.PARSE : LlmTask.EDIT, systemPrompt, sentence, props.maxOutputTokens(), props.timeout(), true);
    }

    private ParseAttempt call(LlmRequest request, LocalDate today, CourseConditions previous, ConditionSchemaValidator validator) {
        LlmResponse response;
        try {
            response = llmClient.complete(request);
        } catch (LlmException e) {
            ParseAttempt.Usage usage = new ParseAttempt.Usage(null, 0, 0, e.latencyMs());
            return ParseAttempt.failure(ParseAttempt.ErrorType.valueOf(e.kind().name()), e.getMessage(), usage);
        }
        ParseAttempt.Usage usage = new ParseAttempt.Usage(
                response.model(), response.inputTokens(), response.outputTokens(), response.latencyMs());

        JsonNode node;
        try {
            node = objectMapper.readTree(extractJsonObject(response.content()));
        } catch (JacksonException | IllegalArgumentException e) {
            return ParseAttempt.rejected(ParseAttempt.ErrorType.INVALID_JSON, abbreviate(response.content()), usage,
                    response.content(), null);
        }

        List<String> schemaErrors = validator.validate(node);
        Set<String> invalidFields = validator.invalidFields(node);
        if (previous != null && node instanceof ObjectNode changes) {
            // LLM이 말하지 않은 필드는 이전 값이 남는다
            ObjectNode merged = objectMapper.valueToTree(previous);
            merged.setAll(changes);
            node = merged;
        }
        if (!schemaErrors.isEmpty()) {
            return ParseAttempt.rejected(ParseAttempt.ErrorType.SCHEMA_INVALID, String.join("; ", schemaErrors), usage,
                    response.content(), validFields(node, invalidFields));
        }

        if (validator == budgetSchemaValidator) {
            node = withTotalBudget((ObjectNode) node, request.userMessage());
        }
        CourseConditions conditions;
        List<String> unsupported = new ArrayList<>();
        try {
            ObjectNode copy = (ObjectNode) node.deepCopy();
            copy.remove("missingFields");
            copy.path("unsupported").forEach(item -> unsupported.add(item.asString()));
            copy.remove("unsupported");
            conditions = objectMapper.treeToValue(copy, CourseConditions.class);
        } catch (JacksonException | IllegalArgumentException e) {
            // 스키마는 통과했지만 2026-02-30 같은 존재하지 않는 날짜
            return ParseAttempt.rejected(ParseAttempt.ErrorType.SCHEMA_INVALID, "값 변환 실패: " + abbreviate(e.getMessage()), usage,
                    response.content(), validFields(node, Set.of()));
        }

        List<String> businessErrors = conditionValidator.validate(conditions, today);
        if (!businessErrors.isEmpty()) {
            return ParseAttempt.rejected(ParseAttempt.ErrorType.BUSINESS_INVALID, String.join("; ", businessErrors), usage,
                    response.content(), validFields(node, conditionValidator.invalidFields(conditions, today)));
        }
        return ParseAttempt.success(conditions, usage, unsupported);
    }

    /** 말한 금액과 기준을 총예산으로 바꾼다. 곱셈은 LLM이 자주 틀려서 서버가 한다. */
    private static ObjectNode withTotalBudget(ObjectNode node, String sentence) {
        ObjectNode result = node.deepCopy();
        JsonNode amount = result.remove("budgetAmount");
        Set<String> units = new HashSet<>();
        result.remove("budgetUnits").forEach(unit -> units.add(unit.asString()));
        Integer people = node.path("people").isNull() ? null : Integer.valueOf(node.path("people").asInt());
        Integer total = amount.isNull() || !amount.canConvertToLong() ? null : BudgetCalculator.total(amount.asLong(),
                units.contains("PER_PERSON"), units.contains("PER_NIGHT"), people, nights(node, sentence));
        return result.put("budget", total);
    }

    /** 조건 JSON에는 박 수가 없어서, 날짜 없이 "2박 3일"만 말한 문장은 규칙으로 읽는다. */
    private static Integer nights(ObjectNode node, String sentence) {
        String start = node.path("startDate").asString("");
        String end = node.path("endDate").asString("");
        return isDate(start) && isDate(end) ? Integer.valueOf((int) ChronoUnit.DAYS.between(LocalDate.parse(start), LocalDate.parse(end)))
                : RuleConditionParser.parseNights(RuleConditionParser.normalize(sentence));
    }

    /** 조건 필드 중 검증에 걸리지 않았고 값으로 바꿀 수 있는 것만 남긴다. */
    private static ObjectNode validFields(JsonNode node, Set<String> invalid) {
        if (!(node instanceof ObjectNode object)) {
            return null;
        }
        ObjectNode valid = object.deepCopy();
        valid.retain(CONDITION_FIELDS);
        valid.remove(invalid);
        for (String date : List.of("startDate", "endDate")) {
            if (valid.path(date).isString() && !isDate(valid.path(date).asString())) {
                valid.remove(date);
            }
        }
        if (valid.path("budget").isNumber() && !valid.path("budget").canConvertToInt()) {
            valid.remove("budget");
        }
        return valid;
    }

    /** 2026-02-30처럼 형식만 맞는 날짜를 거른다. */
    private static boolean isDate(String text) {
        try {
            LocalDate.parse(text);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    static String extractJsonObject(String content) {
        return LlmJson.extractObject(content);
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return null;
        }
        return s.length() > 200 ? s.substring(0, 200) + "..." : s;
    }
}
