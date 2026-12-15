package com.tripit.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.ai.llm.LlmResponse;
import com.tripit.ai.parse.ConditionResolver;
import com.tripit.ai.parse.ConditionSchemaValidator;
import com.tripit.ai.parse.ConditionValidator;
import com.tripit.ai.parse.ParseProperties;
import com.tripit.ai.parse.ParseStrategy;
import com.tripit.ai.parse.RuleCertainty;
import com.tripit.ai.parse.RuleConditionParser;
import com.tripit.ai.prompt.PromptRegistry;
import com.tripit.condition.CourseConditions;
import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** 평가 문장 파일과 채점 방법을 확인한다. 실제 LLM 평가는 EvalRunner로 따로 실행한다. */
class EvaluationTest {

    private final List<EvalCase> cases =
            EvalCase.load(new ClassPathResource("eval/parse_cases.jsonl"), TestFixtures.OBJECT_MAPPER);

    private final List<EvalCase> retryCases =
            EvalCase.load(new ClassPathResource("eval/retry_cases.jsonl"), TestFixtures.OBJECT_MAPPER);

    private final List<EvalCase> newCases =
            EvalCase.load(new ClassPathResource("eval/strategy_cases.jsonl"), TestFixtures.OBJECT_MAPPER);

    @Test
    void 망가뜨린_첫_답은_모두_검증에_걸리고_다시_요청한_답은_그대로_쓴다() {
        String answer = """
                {"startDate":"2026-12-26","endDate":"2026-12-27","people":2,"budget":300000,"region":null,
                 "productTypes":[],"preferences":[],"flexibleDays":0,"missingFields":[]}
                """;
        RetryEvaluator evaluator = new RetryEvaluator(r -> new LlmResponse(answer, "m", 1, 1, 1), new PromptRegistry(),
                TestFixtures.REGIONS, TestFixtures.PREFERENCE_TAGS, new ConditionSchemaValidator(),
                new ConditionValidator(TestFixtures.REGIONS, 14), TestFixtures.OBJECT_MAPPER,
                new ParseProperties(null, null, 0, null, null, null, null, null),
                new RuleConditionParser(TestFixtures.REGIONS, TestFixtures.PREFERENCE_TAGS));

        RetryEvaluator.Report report = evaluator.run("확인", cases, true, 1);

        assertThat(report.count(o -> o.first().rejected())).isEqualTo(cases.size());
        assertThat(report.count(RetryEvaluator.Outcome::rescued)).isEqualTo(cases.size());
        assertThat(report.toTable()).contains("100.0%", "→ 0.0%");

        ConditionValidator validator = new ConditionValidator(TestFixtures.REGIONS, 14);
        List<StrategyEvaluator.Row> rows = new StrategyEvaluator(new ConditionResolver(
                TestFixtures.RULE_PARSER, TestFixtures.RULE_EDITOR,
                new RuleCertainty(TestFixtures.REGIONS, validator), validator, TestFixtures.OBJECT_MAPPER))
                .run(report.outcomes());
        rows.forEach(System.out::print);
        // 다시 요청하지 않으면 문장마다 1회, 다시 요청하면 2회. 규칙 우선은 부르지 않은 문장만큼 줄어든다
        assertThat(rows).hasSize(6).allSatisfy(row ->
                assertThat(row.calls()).isEqualTo((row.total() - row.skipped()) * (row.retry() ? 2 : 1)));
        assertThat(rows).filteredOn(r -> r.strategy() != ParseStrategy.RULE_FIRST).allSatisfy(r ->
                assertThat(r.skipped()).isZero());
    }

    @Test
    void 정답의_지역과_태그는_서비스가_아는_값이고_날짜_순서가_맞다() {
        assertThat(cases).hasSizeGreaterThanOrEqualTo(50);
        assertThat(Stream.of(cases, retryCases, newCases, editCases).flatMap(List::stream)).allSatisfy(c -> {
            CourseConditions e = c.expected();
            assertThat(TestFixtures.PREFERENCE_TAGS.allTags()).containsAll(e.preferences());
            assertThat(c.ambiguous()).as(c.sentence()).isEqualTo(!e.missingFields().isEmpty());
            if (e.region() != null) {
                assertThat(TestFixtures.REGIONS.find(e.region())).as(c.sentence()).isPresent();
            }
            if (e.startDate() != null && e.endDate() != null) {
                assertThat(e.startDate()).isAfterOrEqualTo(c.baseDate());
                assertThat(e.endDate()).isAfterOrEqualTo(e.startDate());
            }
        });
    }

    @Test
    void 정답과_같으면_만점이고_실패하면_모든_필드가_틀린_것으로_센다() {
        CourseConditions expected = cases.get(0).expected();

        assertThat(ParseReport.wrongFields(expected, expected)).isEmpty();
        assertThat(ParseReport.wrongFields(expected, expected.withBudget(1))).containsExactly("budget");
        assertThat(ParseReport.wrongFields(expected, null)).hasSize(ParseReport.fieldCount());
    }

    private final List<EvalCase> editCases =
            EvalCase.load(new ClassPathResource("eval/edit_cases.jsonl"), TestFixtures.OBJECT_MAPPER);

    @Test
    void 이어서_고치는_문장은_모두_쓸_수_있는_이전_조건을_가진다() {
        ConditionValidator validator = new ConditionValidator(TestFixtures.REGIONS, 14);
        assertThat(editCases).allSatisfy(c -> {
            assertThat(c.previous()).isNotNull();
            assertThat(validator.validate(c.previous(), c.baseDate())).isEmpty();
            assertThat(validator.validate(c.expected(), c.baseDate())).isEmpty();
        });
        System.out.print(new ParseEvaluator(TestFixtures.RULE_PARSER, TestFixtures.RULE_EDITOR, null)
                .run(ParseEvaluator.RULE, editCases).toTable());
    }

    @Test
    void 규칙_파서의_정확도를_표로_낸다() {
        ParseReport report = new ParseEvaluator(
                TestFixtures.RULE_PARSER, TestFixtures.RULE_EDITOR, null)
                .run(ParseEvaluator.RULE, cases);

        assertThat(report.fieldAccuracy()).isBetween(0.5, 1.0);
        assertThat(report.toTable()).contains("출처 임의 작성", "완전 일치");
    }

    @Test
    void 같은_seed면_같은_조건이_나온다() {
        LocalDate today = LocalDate.of(2026, 12, 14);
        List<CourseConditions> scenarios = QualityEvaluator.scenarios(50, 7, today, List.of("BUSAN", "JEJU"));

        assertThat(scenarios).isEqualTo(QualityEvaluator.scenarios(50, 7, today, List.of("BUSAN", "JEJU")))
                .allSatisfy(c -> assertThat(c.startDate()).isAfter(today));
    }
}
