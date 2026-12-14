package com.tripit.ai.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.tripit.ai.llm.LlmClient;
import com.tripit.ai.llm.LlmException;
import com.tripit.ai.llm.LlmRequest;
import com.tripit.ai.llm.LlmResponse;
import com.tripit.ai.log.AiCallLog;
import com.tripit.ai.log.AiCallLogger;
import com.tripit.ai.prompt.PromptRegistry;
import com.tripit.common.cache.CaffeineCacheStore;
import com.tripit.support.TestFixtures;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ConditionParseServiceTest {

    private static final String SENTENCE = "12월 26일부터 1박 2일, 친구랑 둘이 30만 원으로 바다 보러 가고 싶어";
    private static final String VALID_JSON = """
            {"startDate":"2026-12-26","endDate":"2026-12-27","people":2,"budget":300000,"region":null,
             "productTypes":[],"preferences":["바다"],"flexibleDays":0,"missingFields":["region"]}
            """;

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-11T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    private final AiCallLogger callLogger = mock(AiCallLogger.class);
    private final AtomicInteger llmCalls = new AtomicInteger();
    private final List<LlmRequest> requests = new ArrayList<>();

    private ConditionParseService service(Function<LlmRequest, LlmResponse> llm) {
        LlmClient client = request -> {
            llmCalls.incrementAndGet();
            requests.add(request);
            return llm.apply(request);
        };
        ParseProperties props = new ParseProperties("parse_v2", Duration.ofSeconds(3), 1000, null);
        ConditionValidator validator = new ConditionValidator(TestFixtures.REGIONS, 14);
        LlmConditionParser llmParser = new LlmConditionParser(client, new PromptRegistry(), TestFixtures.REGIONS,
                TestFixtures.PREFERENCE_TAGS, new ConditionSchemaValidator(), validator, TestFixtures.OBJECT_MAPPER, props);
        RuleConditionParser ruleParser = new RuleConditionParser(TestFixtures.REGIONS, TestFixtures.PREFERENCE_TAGS);
        return new ConditionParseService(llmParser, ruleParser, new SentenceNormalizer(),
                new CaffeineCacheStore<>(Duration.ofHours(1), 100), callLogger, props, clock);
    }

    private static LlmResponse ok(String content) {
        return new LlmResponse(content, "test-model", 1200, 80, 500);
    }

    private AiCallLog lastLog() {
        ArgumentCaptor<AiCallLog> captor = ArgumentCaptor.forClass(AiCallLog.class);
        verify(callLogger, atLeastOnce()).record(captor.capture());
        return captor.getValue();
    }

    @Test
    void LLM_성공하면_그대로_쓰고_로그에_토큰을_남긴다() {
        ParseResult result = service(r -> ok(VALID_JSON)).parse(SENTENCE, null);

        assertThat(result.fallback()).isFalse();
        assertThat(result.promptVersion()).isEqualTo("parse_v2");
        assertThat(result.conditions().budget()).isEqualTo(300_000);
        AiCallLog log = lastLog();
        assertThat(log.isSuccess()).isTrue();
        assertThat(log.isFallback()).isFalse();
        assertThat(log.getInputTokens()).isEqualTo(1200);
        assertThat(log.getModel()).isEqualTo("test-model");
    }

    @Test
    void 프롬프트에_기준일_지역목록_스키마가_들어간다() {
        service(r -> ok(VALID_JSON)).parse(SENTENCE, null);

        String system = requests.get(0).systemPrompt();
        assertThat(system).contains("기준일 = 2026-12-11").contains("GANGNEUNG: 강릉").contains("\"missingFields\"");
        assertThat(system).doesNotContain("{today}").doesNotContain("{regionCodes}").doesNotContain("{jsonSchema}");
        assertThat(requests.get(0).timeout()).isEqualTo(Duration.ofSeconds(3));
    }

    @Test
    void missingFields는_LLM이_준_값이_아니라_서버가_계산한다() {
        // LLM은 region을 missingFields에 넣었지만 region null은 "어디든"이라 필수 누락이 아니다
        ParseResult result = service(r -> ok(VALID_JSON)).parse(SENTENCE, null);

        assertThat(result.missingFields()).isEmpty();
    }

    @Test
    void 같은_문장은_캐시에서_꺼내고_LLM을_다시_부르지_않는다() {
        ConditionParseService service = service(r -> ok(VALID_JSON));
        service.parse(SENTENCE, null);
        ParseResult second = service.parse("  12월 26일부터 1박 2일,   친구랑 둘이 30만 원으로 바다 보러 가고 싶어!  ", null);

        assertThat(llmCalls).hasValue(1);
        assertThat(second.fallback()).isFalse();
        AiCallLog log = lastLog();
        assertThat(log.isCacheHit()).isTrue();
        assertThat(log.getInputTokens()).isZero();
    }

    @Test
    void 타임아웃이면_규칙_파서로_대체한다() {
        ParseResult result = service(r -> {
            throw new LlmException(LlmException.Kind.TIMEOUT, "timeout", 3000);
        }).parse(SENTENCE, null);

        assertThat(result.fallback()).isTrue();
        assertThat(result.conditions().startDate()).isEqualTo("2026-12-26");
        assertThat(result.conditions().people()).isEqualTo(2);
        AiCallLog log = lastLog();
        assertThat(log.isSuccess()).isFalse();
        assertThat(log.isFallback()).isTrue();
        assertThat(log.getValidationError()).startsWith("TIMEOUT");
    }

    @Test
    void JSON이_아니면_대체한다() {
        ParseResult result = service(r -> ok("죄송해요, 잘 모르겠어요.")).parse(SENTENCE, null);

        assertThat(result.fallback()).isTrue();
        assertThat(lastLog().getValidationError()).startsWith("INVALID_JSON");
    }

    @Test
    void 코드블록으로_감싼_JSON은_읽어낸다() {
        ParseResult result = service(r -> ok("```json\n" + VALID_JSON + "\n```")).parse(SENTENCE, null);

        assertThat(result.fallback()).isFalse();
    }

    @Test
    void 스키마_위반이면_대체한다() {
        String wrongType = VALID_JSON.replace("\"people\":2", "\"people\":\"두 명\"");
        ParseResult result = service(r -> ok(wrongType)).parse(SENTENCE, null);

        assertThat(result.fallback()).isTrue();
        assertThat(lastLog().getValidationError()).startsWith("SCHEMA_INVALID");
    }

    @Test
    void 업무_규칙_위반이면_대체한다() {
        String pastDate = VALID_JSON.replace("2026-12-26", "2025-12-26");
        String unknownRegion = VALID_JSON.replace("\"region\":null", "\"region\":\"999\"");

        assertThat(service(r -> ok(pastDate)).parse(SENTENCE, null).fallback()).isTrue();
        assertThat(lastLog().getValidationError()).startsWith("BUSINESS_INVALID").contains("과거");
        assertThat(service(r -> ok(unknownRegion)).parse(SENTENCE, null).fallback()).isTrue();
    }

    @Test
    void 폴백_결과는_캐시하지_않는다() {
        AtomicInteger call = new AtomicInteger();
        ConditionParseService service = service(r -> {
            if (call.incrementAndGet() == 1) {
                throw new LlmException(LlmException.Kind.HTTP_ERROR, "503", 10);
            }
            return ok(VALID_JSON);
        });

        assertThat(service.parse(SENTENCE, null).fallback()).isTrue();
        assertThat(service.parse(SENTENCE, null).fallback()).isFalse();
        assertThat(llmCalls).hasValue(2);
    }

    @Test
    void 캐시_키에는_기준일과_프롬프트_버전이_들어간다() {
        ConditionParseService service = service(r -> ok(VALID_JSON));
        String key = service.cacheKey("parse_v2", java.time.LocalDate.of(2026, 12, 11), "내일 강릉");

        assertThat(key).startsWith("parse_v2:2026-12-11:");
        assertThat(service.cacheKey("parse_v2", java.time.LocalDate.of(2026, 12, 12), "내일 강릉")).isNotEqualTo(key);
    }
}
