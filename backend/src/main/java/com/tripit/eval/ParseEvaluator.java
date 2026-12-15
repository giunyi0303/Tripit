package com.tripit.eval;

import com.tripit.ai.parse.LlmConditionParser;
import com.tripit.ai.parse.ParseAttempt;
import com.tripit.ai.parse.RuleConditionEditor;
import com.tripit.ai.parse.RuleConditionParser;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** 같은 문장을 규칙 파서(rule)와 프롬프트 버전별 LLM으로 변환해 정답과 비교한다. LLM 실패를 규칙으로 대체하지 않는다. */
@Component
public class ParseEvaluator {

    static final String RULE = "rule";

    private final RuleConditionParser ruleParser;
    private final RuleConditionEditor ruleEditor;
    private final LlmConditionParser llmParser;

    public ParseEvaluator(RuleConditionParser ruleParser, RuleConditionEditor ruleEditor, LlmConditionParser llmParser) {
        this.ruleParser = ruleParser;
        this.ruleEditor = ruleEditor;
        this.llmParser = llmParser;
    }

    public ParseReport run(String version, List<EvalCase> cases) {
        List<ParseReport.CaseResult> results = new ArrayList<>();
        for (EvalCase c : cases) {
            long started = System.nanoTime();
            ParseAttempt attempt = parse(version, c);
            ParseAttempt.Usage usage = attempt.usage();
            results.add(new ParseReport.CaseResult(c, attempt.conditions(), attempt.errorSummary(),
                    (System.nanoTime() - started) / 1_000_000,
                    usage == null ? 0 : usage.inputTokens() + usage.outputTokens()));
        }
        return new ParseReport(version, results);
    }

    private ParseAttempt parse(String version, EvalCase c) {
        if (RULE.equals(version)) {
            return c.previous() == null ? ruleParser.parse(c.sentence(), c.baseDate())
                    : ParseAttempt.success(ruleEditor.edit(c.sentence(), c.baseDate(), c.previous()), null);
        }
        // 고치기용이 아닌 프롬프트로 재면 이전 조건을 모르고 해석했을 때의 정확도가 나온다
        return llmParser.parse(c.sentence(), c.baseDate(), version, version.startsWith("parse_edit") ? c.previous() : null);
    }
}
