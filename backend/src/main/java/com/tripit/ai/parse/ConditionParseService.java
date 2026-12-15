package com.tripit.ai.parse;

import com.tripit.ai.log.AiCallLog;
import com.tripit.ai.log.AiCallLogger;
import com.tripit.ai.log.CallType;
import com.tripit.common.cache.CacheStore;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * POST /api/courses/parse 흐름 (노션 5장 시퀀스).
 * 캐시 조회 → LLM 호출 → 스키마·업무 검증 → 검증에 걸리면 한 번 다시 요청 → 그래도 실패하면 규칙 파서로 대체.
 * 규칙 파서를 어떻게 함께 쓸지는 tripit.ai.parse.strategy로 바꾼다 ({@link ParseStrategy}).
 * ai_call_logs에는 LLM 호출마다 한 행을 남긴다. 다시 요청한 문장은 같은 request_id로 두 행이 생긴다.
 */
@Slf4j
@Service
public class ConditionParseService {

    private static final CourseConditions EMPTY = new CourseConditions(null, null, null, null, null, null, null, null);

    private final LlmConditionParser llmParser;
    private final ConditionValidator validator;
    private final PreferenceTagRegistry preferenceTags;
    private final ConditionResolver resolver;
    private final SentenceNormalizer normalizer;
    private final CacheStore<String, ParseResult> cache;
    private final AiCallLogger callLogger;
    private final ParseProperties props;
    private final Clock clock;

    public ConditionParseService(LlmConditionParser llmParser, ConditionResolver resolver,
                                 SentenceNormalizer normalizer, CacheStore<String, ParseResult> parseCache,
                                 AiCallLogger callLogger, ParseProperties props, Clock clock,
                                 ConditionValidator validator, PreferenceTagRegistry preferenceTags) {
        this.llmParser = llmParser;
        this.validator = validator;
        this.preferenceTags = preferenceTags;
        this.resolver = resolver;
        this.normalizer = normalizer;
        this.cache = parseCache;
        this.callLogger = callLogger;
        this.props = props;
        this.clock = clock;
    }

    public ParseResult parse(String sentence, Long memberId) {
        return parse(sentence, null, memberId);
    }

    /** @param previousConditions 이어서 고칠 조건. 이번 문장에서 말한 필드만 바꾼다. 새 문장이면 null */
    public ParseResult parse(String sentence, CourseConditions previousConditions, Long memberId) {
        long started = System.nanoTime();
        String requestId = "parse-" + UUID.randomUUID().toString().substring(0, 8);
        LocalDate today = LocalDate.now(clock);
        CourseConditions previous = usable(previousConditions, today);
        String version = previous == null ? props.promptVersion() : props.editPromptVersion();
        String cacheKey = cacheKey(version, today, sentence) + (previous == null ? "" : ":" + previous);

        Optional<ParseResult> cached = cache.get(cacheKey);
        if (cached.isPresent()) {
            record(AiCallLog.builder()
                    .requestId(requestId).memberId(memberId).promptVersion(version)
                    .inputTokens(0).outputTokens(0).latencyMs(elapsedMs(started))
                    .success(true).fallback(false).cacheHit(true));
            return cached.get();
        }

        ConditionResolver.Resolution resolution = resolver.resolve(sentence, today, previous, props.strategy(),
                () -> llmParser.parseWithRetry(sentence, today, version, previous));
        // 매물이 없는 활동을 꼭 하라고 하면 코스가 하나도 나오지 않으므로 빼고, 반영하지 못했다고 알린다
        CourseConditions conditions = resolution.conditions();
        List<String> unknownActivities = conditions.requiredActivities().stream()
                .filter(name -> !preferenceTags.isActivity(name)).toList();
        List<String> unsupported = resolution.unsupported();
        if (!unknownActivities.isEmpty()) {
            conditions = conditions.withMusts(conditions.requiredActivities().stream().filter(preferenceTags::isActivity).toList(),
                    conditions.stayPolicy());
            unsupported = new java.util.ArrayList<>(unsupported);
            for (String name : unknownActivities) {
                unsupported.add(name + " 꼭 하기");
            }
        }
        ParseResult result = ParseResult.of(conditions, nights(sentence), resolution.fallback(), version, unsupported);
        List<ParseAttempt> attempts = resolution.attempts();
        if (attempts.isEmpty()) {
            // LLM을 부르지 않은 문장도 남겨야 호출을 얼마나 줄였는지 셀 수 있다
            record(callLog(requestId, memberId, version, new ParseAttempt.Usage("rule", 0, 0, 0))
                    .success(true).fallback(false).latencyMs(elapsedMs(started)));
            return result;
        }

        ParseAttempt attempt = attempts.get(attempts.size() - 1);
        String loggedVersion = version;
        int firstLatencyMs = 0;
        if (attempts.size() > 1) {
            ParseAttempt first = attempts.get(0);
            firstLatencyMs = (int) first.usage().latencyMs();
            log.info("LLM 답이 검증에 걸려 다시 요청 requestId={} error={} success={}",
                    requestId, first.errorSummary(), attempt.success());
            record(callLog(requestId, memberId, version, first.usage())
                    .success(false).fallback(false).validationError(first.errorSummary()).latencyMs(firstLatencyMs));
            loggedVersion += "+" + props.retryPromptVersion();
        }
        if (attempt.success()) {
            // 검증을 통과한 LLM 결과만 캐시한다. 폴백 결과를 캐시하면 LLM이 회복돼도 계속 규칙 결과가 나간다.
            cache.put(cacheKey, result);
        } else {
            log.info("LLM 조건 변환 실패 requestId={} source={} error={}",
                    requestId, resolution.source(), attempt.errorSummary());
            if (resolution.source() == ConditionResolver.Source.MERGED) {
                loggedVersion += "+merge";
            }
        }
        AiCallLog.AiCallLogBuilder logBuilder = callLog(requestId, memberId, loggedVersion, attempt.usage())
                .success(attempt.success()).fallback(resolution.fallback()).validationError(attempt.errorSummary());
        // 두 행의 지연을 더하면 사용자가 기다린 시간이다
        record(logBuilder.latencyMs(Math.max(0, elapsedMs(started) - firstLatencyMs)));
        return result;
    }

    /** 조건 JSON에는 박 수가 없어서, 날짜 없이 "2박 3일"만 말한 문장은 규칙으로 읽는다. */
    private Integer nights(String sentence) {
        Integer nights = RuleConditionParser.parseNights(RuleConditionParser.normalize(sentence));
        return nights != null && validator.isAllowedNights(nights) ? nights : null;
    }

    /**
     * 이전 조건은 화면에서 온 값이라 그대로 믿지 않는다. 허용 범위를 벗어난 값과 모르는 태그는 지우고,
     * 남은 것이 없으면 새 문장으로 본다.
     */
    private CourseConditions usable(CourseConditions previous, LocalDate today) {
        if (previous == null) {
            return null;
        }
        Set<String> invalid = validator.invalidFields(previous, today);
        boolean badDates = invalid.contains("startDate");
        CourseConditions usable = new CourseConditions(
                badDates ? null : previous.startDate(), badDates ? null : previous.endDate(),
                invalid.contains("people") ? null : previous.people(),
                invalid.contains("budget") ? null : previous.budget(),
                invalid.contains("region") ? null : previous.region(),
                previous.productTypes().stream().distinct().toList(),
                previous.preferences().stream().filter(preferenceTags.allTags()::contains).distinct().toList(),
                invalid.contains("flexibleDays") ? 0 : previous.flexibleDays(),
                previous.avoid().stream().filter(t -> preferenceTags.allTags().contains(t) || preferenceTags.isActivity(t))
                        .distinct().toList(),
                previous.pace() != null && CourseConditions.PACES.contains(previous.pace()) ? previous.pace() : null,
                previous.fixedFields().stream().filter(CourseConditions.FIXABLE_FIELDS::contains).distinct().toList(),
                previous.requiredActivities().stream().filter(preferenceTags::isActivity).distinct().toList(),
                previous.stayPolicy() != null && CourseConditions.STAY_POLICIES.contains(previous.stayPolicy())
                        ? previous.stayPolicy() : null,
                previous.travelStyle() != null && CourseConditions.TRAVEL_STYLES.contains(previous.travelStyle())
                        ? previous.travelStyle() : null);
        return usable.equals(EMPTY) ? null : usable;
    }

    /**
     * 기준일을 키에 넣어야 "내일부터" 같은 상대 날짜가 날짜가 바뀌면 다시 해석된다.
     * 프롬프트 버전이 바뀌면 이전 버전 결과는 자연스럽게 쓰이지 않는다.
     */
    String cacheKey(String version, LocalDate today, String sentence) {
        return version + ":" + today + ":" + normalizer.hash(normalizer.normalize(sentence));
    }

    private static AiCallLog.AiCallLogBuilder callLog(String requestId, Long memberId, String promptVersion,
                                                      ParseAttempt.Usage usage) {
        return AiCallLog.builder()
                .requestId(requestId).memberId(memberId).promptVersion(promptVersion)
                .model(usage == null ? null : usage.model())
                .inputTokens(usage == null ? 0 : usage.inputTokens())
                .outputTokens(usage == null ? 0 : usage.outputTokens())
                .cacheHit(false);
    }

    private void record(AiCallLog.AiCallLogBuilder builder) {
        callLogger.record(builder.callType(CallType.PARSE).createdAt(LocalDateTime.now(clock.withZone(ZoneOffset.UTC))).build());
    }

    private static int elapsedMs(long startedNanos) {
        return (int) ((System.nanoTime() - startedNanos) / 1_000_000);
    }
}
