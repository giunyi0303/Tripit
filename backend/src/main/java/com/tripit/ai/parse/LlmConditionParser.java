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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * LLM으로 조건을 추출한다. 호출 실패, JSON 파싱 실패, 스키마 위반, 업무 규칙 위반을 모두 실패로 돌려주고
 * 예외를 던지지 않는다. 폴백 여부는 호출하는 쪽(ConditionParseService)이 정한다.
 */
@Component
public class LlmConditionParser implements ConditionParser {

    private final LlmClient llmClient;
    private final PromptRegistry promptRegistry;
    private final RegionRegistry regionRegistry;
    private final PreferenceTagRegistry preferenceTags;
    private final ConditionSchemaValidator schemaValidator;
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
        String systemPrompt = promptRegistry.render(promptVersion, Map.of(
                "today", today.toString(),
                "regionCodes", regionRegistry.toPromptText(),
                "preferenceTags", preferenceTags.toPromptText(),
                "jsonSchema", schemaValidator.schemaText()));
        LlmRequest request = new LlmRequest(LlmTask.PARSE, systemPrompt, sentence, props.maxOutputTokens(), props.timeout(), true);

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
            return ParseAttempt.failure(ParseAttempt.ErrorType.INVALID_JSON, abbreviate(response.content()), usage);
        }

        List<String> schemaErrors = schemaValidator.validate(node);
        if (!schemaErrors.isEmpty()) {
            return ParseAttempt.failure(ParseAttempt.ErrorType.SCHEMA_INVALID, String.join("; ", schemaErrors), usage);
        }

        CourseConditions conditions;
        try {
            ObjectNode copy = (ObjectNode) node.deepCopy();
            copy.remove("missingFields");
            conditions = objectMapper.treeToValue(copy, CourseConditions.class);
        } catch (JacksonException | IllegalArgumentException e) {
            // 스키마는 통과했지만 2026-02-30 같은 존재하지 않는 날짜
            return ParseAttempt.failure(ParseAttempt.ErrorType.SCHEMA_INVALID, "값 변환 실패: " + abbreviate(e.getMessage()), usage);
        }

        List<String> businessErrors = conditionValidator.validate(conditions, today);
        if (!businessErrors.isEmpty()) {
            return ParseAttempt.failure(ParseAttempt.ErrorType.BUSINESS_INVALID, String.join("; ", businessErrors), usage);
        }
        return ParseAttempt.success(conditions, usage);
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
