package com.tripit.ai.place;

import com.tripit.ai.llm.LlmClient;
import com.tripit.ai.llm.LlmException;
import com.tripit.ai.llm.LlmJson;
import com.tripit.ai.llm.LlmRequest;
import com.tripit.ai.llm.LlmResponse;
import com.tripit.ai.llm.LlmTask;
import com.tripit.ai.log.AiCallLog;
import com.tripit.ai.log.AiCallLogger;
import com.tripit.ai.log.CallType;
import com.tripit.ai.prompt.PromptRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 상품명에서 장소 검색어를 LLM으로 뽑는다. 상품명을 그대로 검색해 장소를 못 찾았을 때만 부른다.
 * 같은 상품명은 다시 부르지 않도록 결과를 메모리에 둔다. 호출은 ai_call_logs에 PLACE로 남는다.
 */
@Slf4j
@Component
public class PlaceQueryExtractor {

    static final String PROMPT_VERSION = "place_v1";
    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final int MAX_OUTPUT_TOKENS = 60;
    private static final int MAX_QUERY_LENGTH = 40;
    private static final int MAX_CACHE = 500;

    private final LlmClient llmClient;
    private final PromptRegistry prompts;
    private final AiCallLogger callLogger;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Map<String, Optional<String>> cache = new ConcurrentHashMap<>();

    public PlaceQueryExtractor(LlmClient llmClient, PromptRegistry prompts, AiCallLogger callLogger,
                               ObjectMapper objectMapper, Clock clock) {
        this.llmClient = llmClient;
        this.prompts = prompts;
        this.callLogger = callLogger;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** @return 검색어. LLM이 실패했거나 위치를 알 수 있는 말이 없으면 비어 있다 */
    public Optional<String> extract(String title, Long memberId) {
        AiCallLog.AiCallLogBuilder logBuilder = AiCallLog.builder()
                .requestId("place-" + UUID.randomUUID().toString().substring(0, 8))
                .memberId(memberId)
                .callType(CallType.PLACE)
                .promptVersion(PROMPT_VERSION);
        Optional<String> cached = cache.get(title);
        if (cached != null) {
            record(logBuilder.cacheHit(true).success(true).fallback(false).inputTokens(0).outputTokens(0).latencyMs(0));
            return cached;
        }

        long started = System.nanoTime();
        logBuilder.cacheHit(false);
        Optional<String> query = Optional.empty();
        String error = null;
        try {
            LlmResponse response = llmClient.complete(new LlmRequest(LlmTask.PLACE, prompts.template(PROMPT_VERSION), title,
                    MAX_OUTPUT_TOKENS, TIMEOUT, true));
            logBuilder.model(response.model()).inputTokens(response.inputTokens()).outputTokens(response.outputTokens());
            query = readQuery(response.content());
            if (query == null) {
                error = "INVALID_JSON: " + abbreviate(response.content());
                query = Optional.empty();
            }
        } catch (LlmException e) {
            error = e.kind() + ": " + abbreviate(e.getMessage());
            logBuilder.inputTokens(0).outputTokens(0);
        }

        boolean ok = error == null;
        record(logBuilder.success(ok).fallback(!ok).validationError(error)
                .latencyMs((int) ((System.nanoTime() - started) / 1_000_000)));
        if (ok) {
            if (cache.size() >= MAX_CACHE) {
                cache.clear();
            }
            cache.put(title, query);
        } else {
            log.info("상품명에서 장소 검색어를 뽑지 못함 error={}", error);
        }
        return query;
    }

    /** @return 형식이 틀리면 null, query가 null이거나 쓸 수 없는 값이면 빈 값 */
    private Optional<String> readQuery(String content) {
        JsonNode node;
        try {
            node = objectMapper.readTree(LlmJson.extractObject(content));
        } catch (JacksonException | IllegalArgumentException e) {
            return null;
        }
        if (node == null || !node.has("query")) {
            return null;
        }
        JsonNode query = node.get("query");
        if (query.isNull()) {
            return Optional.empty();
        }
        if (!query.isString()) {
            return null;
        }
        String text = query.asString("").strip();
        return text.isEmpty() || text.length() > MAX_QUERY_LENGTH ? Optional.empty() : Optional.of(text);
    }

    private void record(AiCallLog.AiCallLogBuilder builder) {
        callLogger.record(builder.createdAt(LocalDateTime.now(clock.withZone(ZoneOffset.UTC))).build());
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 200 ? s.substring(0, 200) + "..." : s;
    }
}
