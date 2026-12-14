package com.tripit.eval;

import com.tripit.ai.llm.LlmClient;
import com.tripit.ai.parse.ConditionSchemaValidator;
import com.tripit.ai.parse.ConditionValidator;
import com.tripit.ai.parse.LlmConditionParser;
import com.tripit.ai.parse.ParseAttempt;
import com.tripit.ai.parse.ParseProperties;
import com.tripit.ai.parse.RuleConditionParser;
import com.tripit.ai.prompt.PromptRegistry;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.region.RegionRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 검증에 걸린 답을 다시 요청해 규칙 파서로 넘어가는 비율이 얼마나 주는지, 응답이 얼마나 느려지는지 잰다.
 * 같은 호출에서 첫 시도와 최종 결과를 나눠 보므로 다시 요청하지 않았을 때와 바로 비교할 수 있다.
 */
@Component
public class RetryEvaluator {

    private final LlmClient llmClient;
    private final PromptRegistry prompts;
    private final RegionRegistry regions;
    private final PreferenceTagRegistry preferenceTags;
    private final ConditionSchemaValidator schemaValidator;
    private final ConditionValidator conditionValidator;
    private final ObjectMapper objectMapper;
    private final ParseProperties props;
    private final RuleConditionParser ruleParser;

    public RetryEvaluator(LlmClient llmClient, PromptRegistry prompts, RegionRegistry regions,
                          PreferenceTagRegistry preferenceTags, ConditionSchemaValidator schemaValidator,
                          ConditionValidator conditionValidator, ObjectMapper objectMapper, ParseProperties props,
                          RuleConditionParser ruleParser) {
        this.llmClient = llmClient;
        this.prompts = prompts;
        this.regions = regions;
        this.preferenceTags = preferenceTags;
        this.schemaValidator = schemaValidator;
        this.conditionValidator = conditionValidator;
        this.objectMapper = objectMapper;
        this.props = props;
        this.ruleParser = ruleParser;
    }

    /**
     * @param breakFirst 첫 답을 일부러 망가뜨릴지
     * @param repeat 같은 문장을 몇 번 실행할지
     */
    public Report run(String name, List<EvalCase> cases, boolean breakFirst, int repeat) {
        LlmClient client = breakFirst ? new BrokenOutputClient(llmClient, objectMapper) : llmClient;
        LlmConditionParser parser = new LlmConditionParser(client, prompts, regions, preferenceTags, schemaValidator,
                conditionValidator, objectMapper, props);
        List<Outcome> outcomes = new ArrayList<>();
        for (int i = 0; i < repeat; i++) {
            for (EvalCase c : cases) {
                long started = System.nanoTime();
                List<ParseAttempt> attempts = parser.parseWithRetry(c.sentence(), c.baseDate(), props.promptVersion());
                long totalMs = (System.nanoTime() - started) / 1_000_000;
                outcomes.add(new Outcome(c, attempts, ruleParser.parseConditions(c.sentence(), c.baseDate()), totalMs));
            }
        }
        return new Report(name, outcomes);
    }

    /** @param rule 같은 문장을 규칙 파서로 읽은 결과. 다시 요청하지 않았다면 이 값을 썼다 */
    record Outcome(EvalCase evalCase, List<ParseAttempt> attempts, CourseConditions rule, long totalMs) {

        ParseAttempt first() {
            return attempts.get(0);
        }

        ParseAttempt last() {
            return attempts.get(attempts.size() - 1);
        }

        boolean retried() {
            return attempts.size() > 1;
        }

        boolean rescued() {
            return retried() && last().success();
        }

        boolean matches(CourseConditions actual) {
            return ParseReport.wrongFields(evalCase.expected(), actual).isEmpty();
        }

        private String describeLast() {
            if (!last().success()) {
                return last().errorSummary();
            }
            return matches(last().conditions()) ? "일치" : "다름 " + last().conditions();
        }
    }

    public record Report(String name, List<Outcome> outcomes) {

        long count(Predicate<Outcome> condition) {
            return outcomes.stream().filter(condition).count();
        }

        private long average(Predicate<Outcome> condition, ToLongFunction<Outcome> value) {
            return Math.round(outcomes.stream().filter(condition).mapToLong(value).average().orElse(0));
        }

        private double percent(long n) {
            return outcomes.isEmpty() ? 0 : 100.0 * n / outcomes.size();
        }

        String toTable() {
            long before = count(o -> !o.first().success());
            long after = count(o -> !o.last().success());
            StringBuilder sb = new StringBuilder(String.format("== 다시 요청: %s (%d회)%n", name, outcomes.size()));
            sb.append(String.format("규칙 파서로 넘어간 비율 %.1f%% (%d건) → %.1f%% (%d건)%n",
                    percent(before), before, percent(after), after));
            sb.append(String.format("검증에 걸림 %d건, 다시 요청 %d건, 성공 %d건, 시간이 부족해 요청하지 않음 %d건%n",
                    count(o -> o.first().rejected()), count(Outcome::retried), count(Outcome::rescued),
                    count(o -> o.first().rejected() && !o.retried())));
            sb.append(String.format("성공한 것 중 정답과 모두 일치 %d건, 규칙 파서로 넘어갔다면 %d건%n",
                    count(o -> o.rescued() && o.matches(o.last().conditions())),
                    count(o -> o.rescued() && o.matches(o.rule()))));
            sb.append(String.format("다시 요청한 문장의 평균 응답: 첫 시도 %dms, 전체 %dms, 가장 긴 전체 %dms%n",
                    average(Outcome::retried, o -> o.first().usage().latencyMs()),
                    average(Outcome::retried, Outcome::totalMs),
                    outcomes.stream().filter(Outcome::retried).mapToLong(Outcome::totalMs).max().orElse(0)));
            sb.append(String.format("전체 문장의 평균 응답: 첫 시도 %dms, 전체 %dms%n",
                    average(o -> true, o -> o.first().usage().latencyMs()), average(o -> true, Outcome::totalMs)));
            for (Outcome o : outcomes) {
                if (!o.first().success()) {
                    sb.append(String.format("  %s | %s | %s → %s%n", o.evalCase().sentence(), o.first().errorSummary(),
                            o.retried() ? "다시 요청" : "요청 안 함", o.describeLast()));
                } else if (!o.matches(o.last().conditions())) {
                    sb.append(String.format("  %s | 첫 답 통과 | 다름 %s%n", o.evalCase().sentence(), o.last().conditions()));
                }
            }
            return sb.toString();
        }
    }
}
