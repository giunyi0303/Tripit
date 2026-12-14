package com.tripit.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.ai.parse.RuleConditionParser;
import com.tripit.condition.CourseConditions;
import com.tripit.support.TestFixtures;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** 평가 문장 파일과 채점 방법을 확인한다. 실제 LLM 평가는 EvalRunner로 따로 실행한다. */
class EvaluationTest {

    private final List<EvalCase> cases =
            EvalCase.load(new ClassPathResource("eval/parse_cases.jsonl"), TestFixtures.OBJECT_MAPPER);

    @Test
    void 정답의_지역과_태그는_서비스가_아는_값이고_날짜_순서가_맞다() {
        assertThat(cases).hasSizeGreaterThanOrEqualTo(50).allSatisfy(c -> {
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

    @Test
    void 규칙_파서의_정확도를_표로_낸다() {
        ParseReport report = new ParseEvaluator(
                new RuleConditionParser(TestFixtures.REGIONS, TestFixtures.PREFERENCE_TAGS), null)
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
