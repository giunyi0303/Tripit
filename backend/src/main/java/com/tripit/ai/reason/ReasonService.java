package com.tripit.ai.reason;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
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
import com.tripit.common.cache.CacheStore;
import com.tripit.common.error.NotFoundException;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.course.cache.RecommendResultStore;
import com.tripit.course.cache.RecommendSession;
import com.tripit.course.dto.CourseDto;
import com.tripit.external.ExternalApiConfig;
import com.tripit.region.RegionRegistry;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * POST /api/courses/reasons: 추천 이유 생성 (노션 5장, 12장, 13장).
 *
 * <ol>
 *   <li>requestId로 추천 결과를 찾는다 (없거나 만료되면 404).</li>
 *   <li>코스마다 LLM을 병렬로 부른다. 코스 데이터(JSON)만 주고 "주어진 값 외의 숫자나 장소를 쓰지 말 것".</li>
 *   <li>문장 속 가격·날짜·상품명을 코스 데이터와 대조한다. 불일치, 형식 위반, 호출 실패면 템플릿 문장으로 바꾼다.</li>
 *   <li>코스마다 ai_call_log에 한 행씩 남긴다 (call_type=REASON, request_id=requestId#rank).</li>
 * </ol>
 * 결과는 코스 저장에 쓰려고 항상 보관하지만, 템플릿이 섞였으면 다시 요청했을 때 LLM을 다시 부른다.
 */
@Slf4j
@Service
public class ReasonService {

    private final LlmClient llmClient;
    private final PromptRegistry promptRegistry;
    private final ReasonFactChecker factChecker;
    private final RecommendResultStore recommendStore;
    private final CacheStore<String, ReasonsResponse> cache;
    private final AiCallLogger callLogger;
    private final RegionRegistry regions;
    private final PreferenceTagRegistry preferenceTags;
    private final ObjectMapper objectMapper;
    private final ExecutorService executor;
    private final ReasonProperties props;
    private final Clock clock;

    public ReasonService(LlmClient llmClient, PromptRegistry promptRegistry, ReasonFactChecker factChecker,
                         RecommendResultStore recommendStore, CacheStore<String, ReasonsResponse> reasonCache,
                         AiCallLogger callLogger, RegionRegistry regions, PreferenceTagRegistry preferenceTags,
                         ObjectMapper objectMapper,
                         @Qualifier(ExternalApiConfig.EXTERNAL_CALL_EXECUTOR) ExecutorService executor,
                         ReasonProperties props, Clock clock) {
        this.llmClient = llmClient;
        this.promptRegistry = promptRegistry;
        this.factChecker = factChecker;
        this.recommendStore = recommendStore;
        this.cache = reasonCache;
        this.callLogger = callLogger;
        this.regions = regions;
        this.preferenceTags = preferenceTags;
        this.objectMapper = objectMapper;
        this.executor = executor;
        this.props = props;
        this.clock = clock;
    }

    public ReasonsResponse reasons(String requestId, Long memberId) {
        Optional<ReasonsResponse> cached = cache.get(requestId).filter(ReasonService::allFromLlm);
        if (cached.isPresent()) {
            return cached.get();
        }
        RecommendSession session = recommendStore.findSession(requestId)
                .orElseThrow(() -> new NotFoundException("RECOMMEND_RESULT_NOT_FOUND",
                        "추천 결과가 없거나 만료되었습니다. 다시 추천받아 주세요."));
        String version = props.promptVersion();
        String systemPrompt = promptRegistry.render(version, Map.of());

        List<CourseFacts> facts = session.response().courses().stream()
                .map(course -> CourseFacts.of(session.conditions(), course, regions, preferenceTags))
                .toList();
        if (session.conditions().nothingChosen()) {
            // 조건 없이 무작위로 고른 코스라 조건에 맞춘 이유를 쓸 것이 없다. LLM을 부르지 않는다
            ReasonsResponse response = new ReasonsResponse(requestId, version, facts.stream()
                    .map(f -> new CourseReason(f.rank(), ReasonTemplate.render(f), ReasonSource.TEMPLATE)).toList());
            cache.put(requestId, response);
            return response;
        }
        List<CompletableFuture<CourseReason>> futures = facts.stream()
                .map(f -> CompletableFuture.supplyAsync(() -> generate(requestId, memberId, f, systemPrompt, version), executor))
                .toList();

        // 각 호출에 LLM 타임아웃이 걸려 있지만, 클라이언트가 지키지 않는 경우를 대비해 전체 대기에도 상한을 둔다
        long deadlineNanos = System.nanoTime() + props.timeout().plusSeconds(1).toNanos();
        List<CourseReason> reasons = new ArrayList<>();
        for (int i = 0; i < futures.size(); i++) {
            CourseFacts f = facts.get(i);
            try {
                reasons.add(futures.get(i).get(Math.max(0, deadlineNanos - System.nanoTime()), TimeUnit.NANOSECONDS));
            } catch (TimeoutException | ExecutionException e) {
                futures.get(i).cancel(true);
                log.warn("추천 이유 생성이 끝나지 않아 템플릿으로 대체 requestId={} rank={}", requestId, f.rank());
                reasons.add(new CourseReason(f.rank(), ReasonTemplate.render(f), ReasonSource.TEMPLATE));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                reasons.add(new CourseReason(f.rank(), ReasonTemplate.render(f), ReasonSource.TEMPLATE));
            }
        }
        ReasonsResponse response = new ReasonsResponse(requestId, version, reasons);
        cache.put(requestId, response);
        return response;
    }

    /** 화면에 보여준 추천 이유. 아직 만들지 않았으면 템플릿 문장을 돌려준다 (코스 저장용). */
    public String reasonOf(RecommendSession session, CourseDto course) {
        return cache.get(session.requestId()).stream()
                .flatMap(response -> response.reasons().stream())
                .filter(reason -> reason.rank() == course.rank())
                .map(CourseReason::text)
                .findFirst()
                .orElseGet(() -> ReasonTemplate.render(CourseFacts.of(session.conditions(), course, regions, preferenceTags)));
    }

    /** 코스의 매물이 바뀌면 이전 이유는 맞지 않는다. LLM을 다시 부르지 않고 템플릿 문장으로 바꾼다. */
    public String replaceReason(String requestId, CourseDto changed) {
        RecommendSession session = recommendStore.findSession(requestId).orElseThrow();
        CourseFacts facts = CourseFacts.of(session.conditions(), changed, regions, preferenceTags);
        CourseReason reason = new CourseReason(changed.rank(), ReasonTemplate.render(facts), ReasonSource.TEMPLATE);
        cache.get(requestId).ifPresent(shown -> cache.put(requestId, new ReasonsResponse(requestId, shown.promptVersion(),
                shown.reasons().stream().map(r -> r.rank() == changed.rank() ? reason : r).toList())));
        return reason.text();
    }

    private static boolean allFromLlm(ReasonsResponse response) {
        return !response.reasons().isEmpty()
                && response.reasons().stream().allMatch(r -> r.reasonSource() == ReasonSource.LLM);
    }

    private CourseReason generate(String requestId, Long memberId, CourseFacts facts, String systemPrompt, String version) {
        long started = System.nanoTime();
        AiCallLog.AiCallLogBuilder logBuilder = AiCallLog.builder()
                .requestId(requestId + "#" + facts.rank())
                .memberId(memberId)
                .callType(CallType.REASON)
                .promptVersion(version)
                .cacheHit(false);
        String text = null;
        String error;
        try {
            LlmRequest request = new LlmRequest(LlmTask.REASON, systemPrompt, objectMapper.writeValueAsString(facts),
                    props.maxOutputTokens(), props.timeout(), true);
            LlmResponse response = llmClient.complete(request);
            logBuilder.model(response.model()).inputTokens(response.inputTokens()).outputTokens(response.outputTokens());
            text = readReason(response.content());
            if (text == null) {
                error = "INVALID_JSON: " + abbreviate(response.content());
            } else {
                ReasonFactChecker.Result check = factChecker.check(text, facts);
                error = check.summary();
            }
        } catch (LlmException e) {
            error = e.kind() + ": " + abbreviate(e.getMessage());
            logBuilder.inputTokens(0).outputTokens(0);
        } catch (JacksonException e) {
            error = "INVALID_REQUEST: " + abbreviate(e.getMessage());
        }

        boolean ok = error == null;
        record(logBuilder.success(ok).fallback(!ok).validationError(error == null ? null : truncate(error, 480))
                .latencyMs((int) ((System.nanoTime() - started) / 1_000_000)));
        if (ok) {
            return new CourseReason(facts.rank(), text.trim(), ReasonSource.LLM);
        }
        log.info("추천 이유를 템플릿으로 대체 requestId={} rank={} error={}", requestId, facts.rank(), error);
        return new CourseReason(facts.rank(), ReasonTemplate.render(facts), ReasonSource.TEMPLATE);
    }

    private String readReason(String content) {
        try {
            JsonNode node = objectMapper.readTree(LlmJson.extractObject(content));
            JsonNode reason = node.get("reason");
            return reason != null && reason.isString() ? reason.asString("") : null;
        } catch (JacksonException | IllegalArgumentException e) {
            return null;
        }
    }

    private void record(AiCallLog.AiCallLogBuilder builder) {
        callLogger.record(builder.createdAt(LocalDateTime.now(clock.withZone(ZoneOffset.UTC))).build());
    }

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return null;
        }
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }
}
