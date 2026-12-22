package com.tripit.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.ai.llm.LlmProperties;
import com.tripit.ai.llm.MockLlmClient;
import com.tripit.ai.parse.ConditionSchemaValidator;
import com.tripit.ai.parse.ConditionValidator;
import com.tripit.ai.parse.LlmConditionParser;
import com.tripit.ai.parse.ParseProperties;
import com.tripit.ai.parse.RuleCertainty;
import com.tripit.ai.prompt.PromptRegistry;
import com.tripit.support.TestFixtures;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** 날짜·금액 평가셋이 재려는 것을 재는지 본다. 실제 LLM은 부르지 않는다. */
class CalcEvaluatorTest {

    private final List<EvalCase> cases = EvalCase.load(new ClassPathResource("eval/calc_cases.jsonl"), TestFixtures.OBJECT_MAPPER);
    private final ConditionValidator validator = new ConditionValidator(TestFixtures.REGIONS, 14);

    @Test
    void 모든_문장이_규칙만으로_끝나지_않고_LLM까지_간다() {
        RuleCertainty certainty = new RuleCertainty(TestFixtures.REGIONS, validator);

        assertThat(cases).hasSize(40);
        assertThat(cases).filteredOn(c -> certainty.isCertain(c.sentence(),
                TestFixtures.RULE_PARSER.parseConditions(c.sentence(), c.baseDate()), c.baseDate())).isEmpty();
        assertThat(cases).allSatisfy(c -> assertThat(validator.validate(c.expected(), c.baseDate())).isEmpty());
    }

    @Test
    void 모의_LLM은_버전마다_출력_형식에_맞게_답한다() {
        MockLlmClient mock = new MockLlmClient(TestFixtures.RULE_PARSER, TestFixtures.RULE_EDITOR, TestFixtures.OBJECT_MAPPER,
                Clock.systemUTC(), new LlmProperties.Mock(Duration.ZERO, 0.0), new Random(1));
        LlmConditionParser llmParser = new LlmConditionParser(mock, new PromptRegistry(), TestFixtures.REGIONS,
                TestFixtures.PREFERENCE_TAGS, new ConditionSchemaValidator(), validator, TestFixtures.OBJECT_MAPPER,
                new ParseProperties("parse_v5", Duration.ofSeconds(3), 1000, null, null, null, null, null));
        CalcEvaluator.Report report = new CalcEvaluator(new ParseEvaluator(TestFixtures.RULE_PARSER, TestFixtures.RULE_EDITOR, llmParser))
                .run(List.of("rule", "parse_v3", "parse_v5"), cases, 1);
        System.out.println(report.toTable());

        assertThat(report.rounds().values()).allSatisfy(rounds -> assertThat(rounds.get(0).results())
                .allSatisfy(result -> assertThat(result.error()).isNull()));
        assertThat(report.budgetRate("parse_v5", null)).isEqualTo(report.budgetRate("rule", null));
    }
}
