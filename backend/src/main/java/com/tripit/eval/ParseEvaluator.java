package com.tripit.eval;

import com.tripit.ai.parse.LlmConditionParser;
import com.tripit.ai.parse.ParseAttempt;
import com.tripit.ai.parse.RuleConditionParser;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** 같은 문장을 규칙 파서(rule)와 프롬프트 버전별 LLM으로 변환해 정답과 비교한다. LLM 실패를 규칙으로 대체하지 않는다. */
@Component
public class ParseEvaluator {

    static final String RULE = "rule";

    private final RuleConditionParser ruleParser;
    private final LlmConditionParser llmParser;

    public ParseEvaluator(RuleConditionParser ruleParser, LlmConditionParser llmParser) {
        this.ruleParser = ruleParser;
        this.llmParser = llmParser;
    }

    public ParseReport run(String version, List<EvalCase> cases) {
        List<ParseReport.CaseResult> results = new ArrayList<>();
        for (EvalCase c : cases) {
            long started = System.nanoTime();
            ParseAttempt attempt = RULE.equals(version)
                    ? ruleParser.parse(c.sentence(), c.baseDate())
                    : llmParser.parse(c.sentence(), c.baseDate(), version);
            ParseAttempt.Usage usage = attempt.usage();
            results.add(new ParseReport.CaseResult(c, attempt.conditions(), attempt.errorSummary(),
                    (System.nanoTime() - started) / 1_000_000,
                    usage == null ? 0 : usage.inputTokens() + usage.outputTokens()));
        }
        return new ParseReport(version, results);
    }
}
