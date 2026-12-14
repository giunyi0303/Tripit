package com.tripit.ai.parse;

import com.tripit.ai.log.AiCallLog;
import com.tripit.ai.log.AiCallLogger;
import com.tripit.ai.log.CallType;
import com.tripit.common.cache.CacheStore;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * POST /api/courses/parse 흐름 (노션 5장 시퀀스).
 * 캐시 조회 → LLM 호출 → 스키마·업무 검증 → 실패하면 규칙 파서로 대체 → ai_call_logs 기록.
 */
@Slf4j
@Service
public class ConditionParseService {

    private final LlmConditionParser llmParser;
    private final RuleConditionParser ruleParser;
    private final SentenceNormalizer normalizer;
    private final CacheStore<String, ParseResult> cache;
    private final AiCallLogger callLogger;
    private final ParseProperties props;
    private final Clock clock;

    public ConditionParseService(LlmConditionParser llmParser, RuleConditionParser ruleParser,
                                 SentenceNormalizer normalizer, CacheStore<String, ParseResult> parseCache,
                                 AiCallLogger callLogger, ParseProperties props, Clock clock) {
        this.llmParser = llmParser;
        this.ruleParser = ruleParser;
        this.normalizer = normalizer;
        this.cache = parseCache;
        this.callLogger = callLogger;
        this.props = props;
        this.clock = clock;
    }

    public ParseResult parse(String sentence, Long memberId) {
        long started = System.nanoTime();
        String requestId = "parse-" + UUID.randomUUID().toString().substring(0, 8);
        LocalDate today = LocalDate.now(clock);
        String version = props.promptVersion();
        String cacheKey = cacheKey(version, today, sentence);

        Optional<ParseResult> cached = cache.get(cacheKey);
        if (cached.isPresent()) {
            record(AiCallLog.builder()
                    .requestId(requestId).memberId(memberId).promptVersion(version)
                    .inputTokens(0).outputTokens(0).latencyMs(elapsedMs(started))
                    .success(true).fallback(false).cacheHit(true));
            return cached.get();
        }

        ParseAttempt attempt = llmParser.parse(sentence, today, version);
        ParseAttempt.Usage usage = attempt.usage();
        AiCallLog.AiCallLogBuilder logBuilder = AiCallLog.builder()
                .requestId(requestId).memberId(memberId).promptVersion(version)
                .model(usage == null ? null : usage.model())
                .inputTokens(usage == null ? 0 : usage.inputTokens())
                .outputTokens(usage == null ? 0 : usage.outputTokens())
                .cacheHit(false);

        ParseResult result;
        if (attempt.success()) {
            result = ParseResult.of(attempt.conditions(), false, version);
            // 검증을 통과한 LLM 결과만 캐시한다. 폴백 결과를 캐시하면 LLM이 회복돼도 계속 규칙 결과가 나간다.
            cache.put(cacheKey, result);
            logBuilder.success(true).fallback(false);
        } else {
            log.info("LLM 조건 변환 실패, 규칙 파서로 대체 requestId={} error={}", requestId, attempt.errorSummary());
            result = ParseResult.of(ruleParser.parseConditions(sentence, today), true, version);
            logBuilder.success(false).fallback(true).validationError(attempt.errorSummary());
        }
        record(logBuilder.latencyMs(elapsedMs(started)));
        return result;
    }

    /**
     * 기준일을 키에 넣어야 "내일부터" 같은 상대 날짜가 날짜가 바뀌면 다시 해석된다.
     * 프롬프트 버전이 바뀌면 이전 버전 결과는 자연스럽게 쓰이지 않는다.
     */
    String cacheKey(String version, LocalDate today, String sentence) {
        return version + ":" + today + ":" + normalizer.hash(normalizer.normalize(sentence));
    }

    private void record(AiCallLog.AiCallLogBuilder builder) {
        callLogger.record(builder.callType(CallType.PARSE).createdAt(LocalDateTime.now(clock.withZone(ZoneOffset.UTC))).build());
    }

    private static int elapsedMs(long startedNanos) {
        return (int) ((System.nanoTime() - startedNanos) / 1_000_000);
    }
}
