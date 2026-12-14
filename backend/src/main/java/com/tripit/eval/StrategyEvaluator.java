package com.tripit.eval;

import com.tripit.ai.parse.ConditionResolver;
import com.tripit.ai.parse.ConditionResolver.Resolution;
import com.tripit.ai.parse.ConditionResolver.Source;
import com.tripit.ai.parse.ParseAttempt;
import com.tripit.ai.parse.ParseStrategy;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 같은 LLM 답을 두고 규칙 파서와 합치는 방식만 바꿔 비교한다. LLM을 다시 부르지 않으므로 방식 말고는 다른 것이 없다.
 * 응답시간은 그 방식이 실제로 기다렸을 LLM 시간의 평균이다.
 */
@Component
public class StrategyEvaluator {

    private final ConditionResolver resolver;

    public StrategyEvaluator(ConditionResolver resolver) {
        this.resolver = resolver;
    }

    public List<Row> run(List<RetryEvaluator.Outcome> outcomes) {
        List<Row> rows = new ArrayList<>();
        for (boolean retry : new boolean[]{false, true}) {
            for (ParseStrategy strategy : ParseStrategy.values()) {
                rows.add(row(strategy, retry, outcomes));
            }
        }
        return rows;
    }

    private Row row(ParseStrategy strategy, boolean retry, List<RetryEvaluator.Outcome> outcomes) {
        List<ParseReport.CaseResult> results = new ArrayList<>();
        List<String> skippedWrong = new ArrayList<>();
        int calls = 0;
        int skipped = 0;
        int fallback = 0;
        for (RetryEvaluator.Outcome o : outcomes) {
            EvalCase c = o.evalCase();
            List<ParseAttempt> attempts = retry ? o.attempts() : List.of(o.first());
            Resolution resolution = resolver.resolve(c.sentence(), c.baseDate(), strategy, () -> attempts);
            long ms = resolution.attempts().isEmpty() ? 0 : retry ? o.totalMs() : o.first().usage().latencyMs();
            calls += resolution.attempts().size();
            fallback += resolution.fallback() ? 1 : 0;
            List<String> wrong = ParseReport.wrongFields(c.expected(), resolution.conditions());
            if (resolution.source() == Source.RULE_ONLY) {
                skipped++;
                if (!wrong.isEmpty()) {
                    skippedWrong.add(c.sentence() + " | " + wrong);
                }
            }
            results.add(new ParseReport.CaseResult(c, resolution.conditions(), null, ms, 0));
        }
        ParseReport report = new ParseReport(strategy.name(), results);
        return new Row(strategy, retry, outcomes.size(), calls, skipped, fallback, report.fieldAccuracy(), report.exactRate(),
                results.stream().mapToLong(ParseReport.CaseResult::latencyMs).average().orElse(0), skippedWrong);
    }

    /**
     * @param skipped LLM을 부르지 않은 문장 수
     * @param fallback LLM이 실패해 규칙 파서 값을 일부라도 쓴 문장 수
     * @param skippedWrong LLM을 부르지 않았는데 틀린 문장
     */
    public record Row(ParseStrategy strategy, boolean retry, int total, int calls, int skipped, int fallback,
                      double fieldAccuracy, double exactRate, double averageMs, List<String> skippedWrong) {

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder(String.format(
                    "%-13s 다시 요청 %s | 필드 %.1f%%, 완전 일치 %.1f%% | LLM 호출 %d회 (부르지 않은 문장 %d개) | 규칙 파서 값 사용 %d건 | 평균 %.0fms%n",
                    strategy, retry ? "함  " : "안 함", 100 * fieldAccuracy, 100 * exactRate, calls, skipped, fallback, averageMs));
            skippedWrong.forEach(s -> sb.append("    부르지 않아 틀림 ").append(s).append('\n'));
            return sb.toString();
        }
    }
}
