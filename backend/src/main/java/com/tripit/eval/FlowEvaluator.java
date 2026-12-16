package com.tripit.eval;

import com.tripit.ai.llm.FaultInjectingLlmClient;
import com.tripit.ai.llm.LlmClient;
import com.tripit.ai.llm.LlmResponse;
import com.tripit.ai.reason.CourseFacts;
import com.tripit.ai.llm.LlmProperties;
import com.tripit.ai.log.AiCallLog;
import com.tripit.ai.log.AiCallLogger;
import com.tripit.ai.parse.ConditionResolver;
import com.tripit.ai.parse.ConditionSchemaValidator;
import com.tripit.ai.parse.ConditionValidator;
import com.tripit.ai.parse.LlmConditionParser;
import com.tripit.ai.parse.ParseAttempt;
import com.tripit.ai.parse.ParseProperties;
import com.tripit.ai.prompt.PromptRegistry;
import com.tripit.ai.reason.CourseReason;
import com.tripit.ai.reason.ReasonFactChecker;
import com.tripit.ai.reason.ReasonProperties;
import com.tripit.ai.reason.ReasonService;
import com.tripit.ai.reason.ReasonSource;
import com.tripit.common.cache.CaffeineCacheStore;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.course.CourseRecommendService;
import com.tripit.course.cache.RecommendResultStore;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.RecommendResponse;
import com.tripit.external.ExternalApiConfig;
import com.tripit.region.RegionRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 문장 입력부터 추천 이유까지 이어서 실행한다. LLM 일부를 일부러 실패시켜도 추천까지 가는지,
 * 추천 이유가 코스 데이터와 어긋나는 비율이 얼마인지 잰다.
 *
 * <p>정답 조건으로 추천했을 때 코스가 나오는 문장만 쓴다. 매물이 없는 지역은 LLM과 관계없이 실패하기 때문이다.
 * 문장의 날짜는 기준일이 오늘이 되도록 옮겨서 추천한다.
 */
@Component
public class FlowEvaluator {

    private final LlmClient llmClient;
    private final PromptRegistry prompts;
    private final RegionRegistry regions;
    private final PreferenceTagRegistry preferenceTags;
    private final ConditionSchemaValidator schemaValidator;
    private final ConditionValidator conditionValidator;
    private final ObjectMapper objectMapper;
    private final ParseProperties parseProps;
    private final ConditionResolver resolver;
    private final CourseRecommendService recommendService;
    private final RecommendResultStore recommendStore;
    private final ReasonFactChecker factChecker;
    private final ReasonProperties reasonProps;
    private final ExecutorService executor;
    private final Clock clock;

    public FlowEvaluator(LlmClient llmClient, PromptRegistry prompts, RegionRegistry regions,
                         PreferenceTagRegistry preferenceTags, ConditionSchemaValidator schemaValidator,
                         ConditionValidator conditionValidator, ObjectMapper objectMapper, ParseProperties parseProps,
                         ConditionResolver resolver, CourseRecommendService recommendService,
                         RecommendResultStore recommendStore, ReasonFactChecker factChecker, ReasonProperties reasonProps,
                         @Qualifier(ExternalApiConfig.EXTERNAL_CALL_EXECUTOR) ExecutorService executor, Clock clock) {
        this.llmClient = llmClient;
        this.prompts = prompts;
        this.regions = regions;
        this.preferenceTags = preferenceTags;
        this.schemaValidator = schemaValidator;
        this.conditionValidator = conditionValidator;
        this.objectMapper = objectMapper;
        this.parseProps = parseProps;
        this.resolver = resolver;
        this.recommendService = recommendService;
        this.recommendStore = recommendStore;
        this.factChecker = factChecker;
        this.reasonProps = reasonProps;
        this.executor = executor;
        this.clock = clock;
    }

    public Report run(double failureRate, long seed, List<EvalCase> cases) {
        LlmClient client = failureRate <= 0 ? llmClient : new FaultInjectingLlmClient(llmClient,
                new LlmProperties.FaultInjection(failureRate, null), new Random(seed));
        LlmConditionParser llmParser = new LlmConditionParser(client, prompts, regions, preferenceTags, schemaValidator,
                conditionValidator, objectMapper, parseProps);
        // 호출 기록은 회원이 있어야 저장되므로 DB 대신 메모리에 모아 실패 원인을 센다
        List<AiCallLog> reasonLogs = Collections.synchronizedList(new ArrayList<>());
        ReasonService reasonService = new ReasonService(client, prompts, factChecker, recommendStore,
                new CaffeineCacheStore<>(Duration.ofMinutes(10), 1000), new AiCallLogger(reasonLogs::add), regions,
                preferenceTags, objectMapper, executor, reasonProps, clock);

        List<Outcome> outcomes = new ArrayList<>();
        for (EvalCase c : cases) {
            if (recommend(c, c.expected()) == null) {
                continue;
            }
            ConditionResolver.Resolution resolution = resolver.resolve(c.sentence(), c.baseDate(), parseProps.strategy(),
                    () -> llmParser.parseWithRetry(c.sentence(), c.baseDate(), parseProps.promptVersion()));
            List<ParseAttempt> attempts = resolution.attempts();
            String llmError = attempts.isEmpty() ? null : attempts.get(attempts.size() - 1).errorSummary();
            CourseConditions parsed = resolution.conditions();
            boolean correct = ParseReport.wrongFields(c.expected(), parsed).isEmpty();
            RecommendResponse response = recommend(c, parsed);
            List<CourseReason> reasons = response == null ? List.of()
                    : reasonService.reasons(response.requestId(), null).reasons();
            outcomes.add(new Outcome(c.sentence(), llmError, attempts.size() > 1, correct,
                    response == null ? List.of() : response.courses(), reasons));
        }
        return new Report(failureRate, outcomes, List.copyOf(reasonLogs));
    }

    /**
     * 추천 이유만 잰다. 문장 변환은 건너뛰고 정답 조건으로 바로 추천하므로 LLM은 이유를 만들 때만 부른다(코스마다 한 번).
     * 선호가 있는 문장을 먼저 쓴다. 대조에 걸린 문장은 LLM이 쓴 원문과 코스 값을 함께 적어 사람이 맞게 걸렀는지 본다.
     *
     * @param limit 코스가 나온 문장을 이만큼만 쓴다
     */
    public String runReasons(int limit, List<EvalCase> cases) {
        // 템플릿으로 바뀐 문장도 원문을 보려고 LLM 답을 사용자 메시지(코스 데이터)별로 모은다
        java.util.Map<String, String> answers = new java.util.concurrent.ConcurrentHashMap<>();
        LlmClient capturing = request -> {
            LlmResponse response = llmClient.complete(request);
            answers.put(request.userMessage(), response.content());
            return response;
        };
        List<AiCallLog> logs = Collections.synchronizedList(new ArrayList<>());
        ReasonService reasonService = new ReasonService(capturing, prompts, factChecker, recommendStore,
                new CaffeineCacheStore<>(Duration.ofMinutes(10), 1000), new AiCallLogger(logs::add), regions,
                preferenceTags, objectMapper, executor, reasonProps, clock);
        List<EvalCase> ordered = new ArrayList<>(cases.stream().filter(c -> !c.expected().preferences().isEmpty()).toList());
        cases.stream().filter(c -> c.expected().preferences().isEmpty()).forEach(ordered::add);

        int used = 0;
        int total = 0;
        int failed = 0;
        int onlyNew = 0;
        int withUnmatched = 0;
        java.util.Map<String, Integer> kinds = new java.util.TreeMap<>();
        StringBuilder detail = new StringBuilder();
        StringBuilder passedText = new StringBuilder();
        for (EvalCase c : ordered) {
            if (used >= limit) {
                break;
            }
            RecommendResponse response = recommend(c, c.expected());
            if (response == null) {
                continue;
            }
            used++;
            reasonService.reasons(response.requestId(), null);
            CourseConditions conditions = recommendService.findSession(response.requestId()).orElseThrow().conditions();
            for (CourseDto course : response.courses()) {
                CourseFacts facts = CourseFacts.of(conditions, course, regions, preferenceTags);
                String raw = answers.get(objectMapper.writeValueAsString(facts));
                if (raw == null) {
                    continue;
                }
                total++;
                withUnmatched += facts.unmatchedPreferences().isEmpty() ? 0 : 1;
                String text = readReason(raw);
                if (text == null) {
                    failed++;
                    kinds.merge("JSON 아님", 1, Integer::sum);
                    continue;
                }
                ReasonFactChecker.Result result = factChecker.check(text, facts);
                if (result.passed()) {
                    // 통과한 문장도 남겨 사람이 놓친 것이 없는지 읽는다
                    passedText.append(String.format("  「%s」%n    ← 총액 %,d원, 인원 %d, 코스에 없는 선호 %s%n", text,
                            facts.totalPrice(), facts.people(), facts.unmatchedPreferences()));
                    continue;
                }
                failed++;
                result.formatErrors().forEach(e -> kinds.merge("형식", 1, Integer::sum));
                result.mismatches().forEach(m -> kinds.merge(m.replaceAll("\\s.*", ""), 1, Integer::sum));
                boolean newOnly = result.formatErrors().isEmpty() && result.mismatches().stream().allMatch(m ->
                        m.startsWith("총액 ") || m.startsWith("1인당 금액 ") || m.startsWith("코스에 없는 선호 "));
                onlyNew += newOnly ? 1 : 0;
                detail.append(String.format("  %s%s%n    「%s」%n    ← 총액 %,d원, 인원 %d, 선호 %s, 코스에 없는 선호 %s%n",
                        newOnly ? "[새 규칙] " : "", result.summary(), text, facts.totalPrice(), facts.people(),
                        facts.preferences(), facts.unmatchedPreferences()));
            }
        }
        return String.format("== 추천 이유 대조: %d문장, 이유 %d개 (코스에 없는 선호가 있는 코스 %d개)%n", used, total, withUnmatched)
                + String.format("걸림 %d개 (%.1f%%), 그중 새 규칙(총액·1인당 자리, 없는 선호)으로만 걸린 것 %d개%n",
                        failed, total == 0 ? 0 : 100.0 * failed / total, onlyNew)
                + "걸린 항목별: " + kinds + System.lineSeparator() + detail
                + "통과한 문장:" + System.lineSeparator() + passedText;
    }

    private String readReason(String content) {
        try {
            tools.jackson.databind.JsonNode node = objectMapper.readTree(com.tripit.ai.llm.LlmJson.extractObject(content));
            tools.jackson.databind.JsonNode reason = node.get("reason");
            return reason != null && reason.isString() ? reason.asString("") : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 필수 조건이 비었거나 코스가 없으면 null. */
    private RecommendResponse recommend(EvalCase c, CourseConditions conditions) {
        if (!conditions.missingFields().isEmpty()) {
            return null;
        }
        LocalDate today = LocalDate.now(clock);
        long shift = ChronoUnit.DAYS.between(c.baseDate(), today);
        CourseConditions shifted = conditions.withDates(
                conditions.startDate().plusDays(shift), conditions.endDate().plusDays(shift));
        if (!conditionValidator.validate(shifted, today).isEmpty()) {
            return null;
        }
        RecommendResponse response = recommendService.recommend(shifted);
        return response.courses().isEmpty() ? null : response;
    }

    /**
     * @param llmError 문장 변환 LLM이 실패한 이유. 성공했으면 null
     * @param retried 검증에 걸려 다시 요청했는지
     * @param correct 규칙 파서로 대체한 결과까지 포함해 조건이 정답과 모두 같은지
     * @param courses 추천한 코스. 만들지 못했으면 비어 있다
     */
    record Outcome(String sentence, String llmError, boolean retried, boolean correct, List<CourseDto> courses,
                   List<CourseReason> reasons) {

        boolean recommended() {
            return !courses.isEmpty();
        }
    }

    public record Report(double failureRate, List<Outcome> outcomes, List<AiCallLog> reasonLogs) {

        private long reasonErrors(String prefix) {
            return reasonLogs.stream()
                    .filter(l -> l.getValidationError() != null && l.getValidationError().startsWith(prefix)).count();
        }

        String toTable() {
            long recommended = outcomes.stream().filter(Outcome::recommended).count();
            long replaced = reasonLogs.stream().filter(l -> !l.isSuccess()).count();
            long mismatched = reasonErrors("FACT_MISMATCH");
            long format = reasonErrors("FORMAT_INVALID");
            StringBuilder sb = new StringBuilder(String.format("== 전체 흐름: LLM 실패 주입 %.0f%%, %d문장%n",
                    failureRate * 100, outcomes.size()));
            sb.append(String.format("문장 변환 LLM 실패 %d건 (규칙 파서로 대체), 다시 요청 %d건 중 성공 %d건%n",
                    outcomes.stream().filter(o -> o.llmError() != null).count(),
                    outcomes.stream().filter(Outcome::retried).count(),
                    outcomes.stream().filter(o -> o.retried() && o.llmError() == null).count()));
            sb.append(String.format("추천까지 성공 %d건 (%.1f%%), 대체가 없었다면 %d건, 조건까지 모두 맞은 것은 %d건%n",
                    recommended, 100.0 * recommended / outcomes.size(),
                    outcomes.stream().filter(o -> o.recommended() && o.llmError() == null).count(),
                    outcomes.stream().filter(o -> o.recommended() && o.correct()).count()));
            sb.append(String.format("추천 이유 %d개 중 템플릿 대체 %d개: 사실 불일치 %d, 형식 위반 %d, 호출·JSON 실패 %d%n",
                    reasonLogs.size(), replaced, mismatched, format, replaced - mismatched - format));
            for (Outcome o : outcomes) {
                if (!o.correct() || !o.recommended()) {
                    sb.append(String.format("  %s %s | %s%n", o.recommended() ? "조건 다름" : "추천 실패", o.sentence(), o.llmError()));
                }
            }
            reasonLogs.stream().filter(l -> !l.isSuccess())
                    .forEach(l -> sb.append("  이유 대체 ").append(l.getValidationError()).append('\n'));
            // 숫자·이름 대조로 거르지 못하는 표현은 사람이 읽고 확인한다
            for (Outcome o : outcomes) {
                for (int i = 0; i < o.reasons().size(); i++) {
                    if (o.reasons().get(i).reasonSource() == ReasonSource.LLM) {
                        sb.append("  이유 ").append(o.reasons().get(i).text()).append("\n    ← ")
                                .append(describe(o.courses().get(i))).append('\n');
                    }
                }
            }
            return sb.toString();
        }

        private static String describe(CourseDto course) {
            String items = course.items().stream()
                    .map(i -> i.dayNo() + "일차 " + i.title() + " " + i.price())
                    .collect(Collectors.joining(", "));
            String fillers = course.fillers().stream().map(f -> f.title()).collect(Collectors.joining(", "));
            return items + " | 합계 " + course.totalPrice() + " / 원가 " + course.totalOriginPrice() + " | 주변 " + fillers;
        }
    }
}
