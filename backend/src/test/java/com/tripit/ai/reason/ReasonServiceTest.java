package com.tripit.ai.reason;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.tripit.ai.llm.LlmClient;
import com.tripit.ai.llm.LlmException;
import com.tripit.ai.llm.LlmRequest;
import com.tripit.ai.llm.LlmResponse;
import com.tripit.ai.llm.LlmTask;
import com.tripit.ai.log.AiCallLog;
import com.tripit.ai.log.AiCallLogger;
import com.tripit.ai.log.CallType;
import com.tripit.ai.prompt.PromptRegistry;
import com.tripit.common.cache.CaffeineCacheStore;
import com.tripit.common.error.NotFoundException;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import com.tripit.course.cache.RecommendResultStore;
import com.tripit.course.cache.RecommendSession;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.CourseItemDto;
import com.tripit.course.dto.RecommendResponse;
import com.tripit.support.TestFixtures;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ReasonServiceTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);
    private static final String REQUEST_ID = "rec-20261211-abcd1234";

    private final RecommendResultStore store = TestFixtures.store();
    private final AiCallLogger callLogger = mock(AiCallLogger.class);
    private final List<LlmRequest> requests = new ArrayList<>();
    private final AtomicReference<Function<LlmRequest, String>> answer = new AtomicReference<>();

    private final LlmClient llm = request -> {
        synchronized (requests) {
            requests.add(request);
        }
        return new LlmResponse(answer.get().apply(request), "test-model", 100, 30, 5);
    };

    private final ReasonService service = new ReasonService(llm, new PromptRegistry(),
            new ReasonFactChecker(TestFixtures.REGIONS, ReasonProperties.defaults()), store,
            new CaffeineCacheStore<>(Duration.ofHours(1), 100), callLogger, TestFixtures.REGIONS,
            TestFixtures.PREFERENCE_TAGS, TestFixtures.OBJECT_MAPPER, TestFixtures.EXECUTOR, ReasonProperties.defaults(),
            Clock.fixed(Instant.parse("2026-12-11T01:00:00Z"), ZoneId.of("Asia/Seoul")));

    private void saveSession() {
        CourseDto course = new CourseDto(1, DAY1, DAY1.plusDays(1), "GANGNEUNG",
                List.of(new CourseItemDto(10L, 1, ProductType.STAY, "강릉 오션뷰 호텔", DAY1.atTime(15, 0),
                                DAY1.plusDays(1).atTime(11, 0), 109_000, 159_000, 1, 1, null, false, 2, null, 37.79, 128.91),
                        new CourseItemDto(11L, 1, ProductType.EXPERIENCE, "강릉 도자기 공방", DAY1.plusDays(1).atTime(15, 30),
                                DAY1.plusDays(1).atTime(17, 30), 31_000, 51_000, 2, 1, 12, false, 2, null, 37.80, 128.90)),
                List.of(), 140_000, 210_000, 0.6, true);
        CourseDto second = new CourseDto(2, DAY1, DAY1.plusDays(1), "GANGNEUNG", List.of(course.items().get(0)),
                List.of(), 109_000, 159_000, 0.4, true);
        RecommendResponse response = new RecommendResponse(REQUEST_ID, List.of(course, second), false, null, null);
        CourseConditions conditions = new CourseConditions(DAY1, DAY1.plusDays(1), 2, 300_000, "GANGNEUNG", null, List.of("바다", "온천"), 0);
        store.saveSession(new RecommendSession(REQUEST_ID, conditions, response));
    }

    @Test
    void 사실_대조를_통과하면_LLM_문장을_쓰고_코스마다_로그를_남긴다() {
        saveSession();
        answer.set(r -> r.userMessage().contains("도자기")
                ? "{\"reason\": \"「강릉 도자기 공방」까지 140,000원에 즐길 수 있는 1박 2일 코스예요.\"}"
                : "{\"reason\": \"「강릉 오션뷰 호텔」을 원가보다 50,000원 저렴하게 묵을 수 있어요.\"}");

        ReasonsResponse response = service.reasons(REQUEST_ID, null);

        assertThat(response.promptVersion()).isEqualTo("reason_v2");
        assertThat(response.reasons()).extracting(CourseReason::rank).containsExactly(1, 2);
        assertThat(response.reasons()).extracting(CourseReason::reasonSource).containsOnly(ReasonSource.LLM);
        assertThat(requests).allSatisfy(r -> {
            assertThat(r.task()).isEqualTo(LlmTask.REASON);
            assertThat(r.timeout()).isEqualTo(Duration.ofSeconds(5));
            assertThat(r.userMessage()).contains("\"savedAmount\":").contains("\"region\":\"강릉\"").doesNotContain("regionCode");
        });

        ArgumentCaptor<AiCallLog> logs = ArgumentCaptor.forClass(AiCallLog.class);
        verify(callLogger, times(2)).record(logs.capture());
        assertThat(logs.getAllValues()).allSatisfy(log -> {
            assertThat(log.getCallType()).isEqualTo(CallType.REASON);
            assertThat(log.isSuccess()).isTrue();
            assertThat(log.getPromptVersion()).isEqualTo("reason_v2");
        });
        assertThat(logs.getAllValues()).extracting(AiCallLog::getRequestId)
                .containsExactlyInAnyOrder(REQUEST_ID + "#1", REQUEST_ID + "#2");
    }

    @Test
    void 코스에_없는_선호는_LLM에_넘기지_않는다() {
        saveSession();
        answer.set(request -> "{\"reason\": \"강릉 코스예요.\"}");

        service.reasons(REQUEST_ID, 1L);

        // 오션뷰 호텔이 있어 바다는 맞지만 온천은 코스에 없다
        assertThat(requests).isNotEmpty().allSatisfy(r ->
                assertThat(r.userMessage()).contains("바다").doesNotContain("온천", "budget"));
    }

    @Test
    void 사실과_다르면_템플릿으로_바꾸고_FACT_MISMATCH를_남긴다() {
        saveSession();
        answer.set(r -> "{\"reason\": \"원가보다 90,000원 저렴한 코스예요.\"}");

        ReasonsResponse response = service.reasons(REQUEST_ID, null);

        assertThat(response.reasons()).extracting(CourseReason::reasonSource).containsOnly(ReasonSource.TEMPLATE);
        assertThat(response.reasons().get(0).text()).startsWith("원가 대비 33% 저렴한 강릉 1박 2일 코스예요.");
        ArgumentCaptor<AiCallLog> logs = ArgumentCaptor.forClass(AiCallLog.class);
        verify(callLogger, times(2)).record(logs.capture());
        assertThat(logs.getAllValues()).allSatisfy(log -> {
            assertThat(log.isSuccess()).isFalse();
            assertThat(log.isFallback()).isTrue();
            assertThat(log.getValidationError()).startsWith("FACT_MISMATCH: 금액 90,000원");
        });
    }

    @Test
    void LLM_호출이_실패하거나_JSON이_아니면_템플릿() {
        saveSession();
        answer.set(r -> {
            if (r.userMessage().contains("도자기")) {
                throw new LlmException(LlmException.Kind.TIMEOUT, "타임아웃", 5000);
            }
            return "추천 이유를 말씀드리면...";
        });

        ReasonsResponse response = service.reasons(REQUEST_ID, null);

        assertThat(response.reasons()).extracting(CourseReason::reasonSource).containsOnly(ReasonSource.TEMPLATE);
        ArgumentCaptor<AiCallLog> logs = ArgumentCaptor.forClass(AiCallLog.class);
        verify(callLogger, times(2)).record(logs.capture());
        assertThat(logs.getAllValues()).extracting(AiCallLog::getValidationError)
                .anySatisfy(e -> assertThat(e).startsWith("TIMEOUT"))
                .anySatisfy(e -> assertThat(e).startsWith("INVALID_JSON"));
    }

    @Test
    void 모두_LLM_문장이면_캐시하고_템플릿이_섞이면_다시_부른다() {
        saveSession();
        answer.set(r -> "{\"reason\": \"「강릉 오션뷰 호텔」이 들어간 코스예요.\"}");
        service.reasons(REQUEST_ID, null);
        service.reasons(REQUEST_ID, null);
        assertThat(requests).hasSize(2); // 두 번째는 캐시

        String other = "rec-20261211-other";
        RecommendSession session = store.findSession(REQUEST_ID).orElseThrow();
        store.saveSession(new RecommendSession(other, session.conditions(),
                new RecommendResponse(other, session.response().courses(), false, null, null)));
        answer.set(r -> "{\"reason\": \"90,000원 아껴요.\"}");
        service.reasons(other, null);
        service.reasons(other, null);
        assertThat(requests).hasSize(6); // 템플릿이 섞여 캐시하지 않음
    }

    @Test
    void 추천_결과가_없으면_404() {
        assertThatThrownBy(() -> service.reasons("rec-none", null))
                .isInstanceOfSatisfying(NotFoundException.class,
                        e -> assertThat(e.code()).isEqualTo("RECOMMEND_RESULT_NOT_FOUND"));
        verify(callLogger, times(0)).record(any());
    }
}
