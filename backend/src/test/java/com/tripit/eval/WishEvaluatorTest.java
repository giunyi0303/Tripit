package com.tripit.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.ai.parse.RuleConditionParser;
import com.tripit.support.TestFixtures;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** 희망사항 평가셋을 규칙 파서로만 읽는다. LLM은 부르지 않는다. */
class WishEvaluatorTest {

    private final RuleConditionParser parser = new RuleConditionParser(TestFixtures.REGIONS, TestFixtures.PREFERENCE_TAGS);
    private final WishEvaluator evaluator = new WishEvaluator(parser, null);

    @Test
    void 규칙_파서는_싫다는_취향을_선호로_읽지_않는다() {
        List<WishEvaluator.WishCase> cases =
                WishEvaluator.WishCase.load(new ClassPathResource("eval/wish_cases.jsonl"), TestFixtures.OBJECT_MAPPER);
        WishEvaluator.Report report = evaluator.run(List.of("rule"), cases);
        System.out.println(report.toTable());

        WishEvaluator.Row rule = report.rows().get(0);
        assertThat(cases).hasSize(55);
        assertThat(rule.count(WishEvaluator.Answer::dislikeAsLike)).isZero();
        assertThat(rule.rate(WishEvaluator.Answer::avoidRight)).isGreaterThanOrEqualTo(90);
        assertThat(rule.rate(WishEvaluator.Answer::paceRight)).isGreaterThanOrEqualTo(90);
        assertThat(rule.rate(WishEvaluator.Answer::mustsRight)).isGreaterThanOrEqualTo(90);
        assertThat(rule.rate(WishEvaluator.Answer::styleRight)).isGreaterThanOrEqualTo(90);
    }
}
