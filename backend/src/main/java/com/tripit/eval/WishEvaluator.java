package com.tripit.eval;

import com.tripit.ai.parse.ConditionResolver;
import com.tripit.ai.parse.LlmConditionParser;
import com.tripit.ai.parse.ParseAttempt;
import com.tripit.ai.parse.RuleConditionParser;
import com.tripit.condition.CourseConditions;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 희망사항 문장("등산은 싫어", "이동 적게", "아이랑")을 규칙 파서와 프롬프트 버전별 LLM으로 읽어 정답과 비교한다.
 * LLM 버전마다 서비스에서 쓰는 "규칙 보정"(규칙으로 찾은 희망사항을 더하고 싫다는 취향을 선호에서 뺌)을 한 줄 더 보여 준다.
 * 보정 줄은 같은 LLM 답으로 계산하므로 LLM을 더 부르지 않는다.
 */
@Component
public class WishEvaluator {

    private final RuleConditionParser ruleParser;
    private final LlmConditionParser llmParser;

    public WishEvaluator(RuleConditionParser ruleParser, LlmConditionParser llmParser) {
        this.ruleParser = ruleParser;
        this.llmParser = llmParser;
    }

    /**
     * @param unsupported 반영하지 못한다고 알려야 하는 희망사항. 앞 단어("아이", "반려동물")가 들어 있으면 맞은 것으로 본다
     */
    public record WishCase(String sentence, LocalDate baseDate, CourseConditions expected, List<String> unsupported) {

        public WishCase {
            unsupported = unsupported == null ? List.of() : List.copyOf(unsupported);
        }

        public static List<WishCase> load(Resource file, ObjectMapper objectMapper) {
            try {
                return file.getContentAsString(StandardCharsets.UTF_8).lines()
                        .filter(line -> !line.isBlank())
                        .map(line -> objectMapper.readValue(line, WishCase.class))
                        .toList();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    record Answer(WishCase wishCase, CourseConditions actual, List<String> unsupported, int tokens) {

        boolean failed() {
            return actual == null;
        }

        boolean avoidRight() {
            return !failed() && Set.copyOf(actual.avoid()).equals(Set.copyOf(wishCase.expected().avoid()));
        }

        boolean paceRight() {
            return !failed() && Objects.equals(actual.pace(), wishCase.expected().pace());
        }

        boolean fixedRight() {
            return !failed() && Set.copyOf(actual.fixedFields()).equals(Set.copyOf(wishCase.expected().fixedFields()));
        }

        boolean preferencesRight() {
            return !failed() && Set.copyOf(actual.preferences()).equals(Set.copyOf(wishCase.expected().preferences()));
        }

        /** 꼭 할 활동, 숙소 조건(모든 밤), 숙소를 뺀 상품 유형이 맞았는지. */
        boolean mustsRight() {
            CourseConditions e = wishCase.expected();
            return !failed() && Set.copyOf(actual.requiredActivities()).equals(Set.copyOf(e.requiredActivities()))
                    && Objects.equals(actual.stayPolicy(), e.stayPolicy())
                    && Set.copyOf(actual.productTypes()).equals(Set.copyOf(e.productTypes()));
        }

        boolean styleRight() {
            return !failed() && Objects.equals(actual.travelStyle(), wishCase.expected().travelStyle());
        }

        /** 싫다고 한 취향을 좋아하는 것으로 읽었는지 ("등산은 싫어" → 선호 산). */
        boolean dislikeAsLike() {
            return !failed() && actual.preferences().stream().anyMatch(wishCase.expected().avoid()::contains);
        }

        boolean unsupportedRight() {
            if (failed() || unsupported.size() != wishCase.unsupported().size()) {
                return false;
            }
            return wishCase.unsupported().stream()
                    .allMatch(label -> unsupported.stream().anyMatch(said -> said.contains(label.split(" ")[0])));
        }

        /** 날짜, 인원, 예산, 지역이 맞았는지. 희망사항 때문에 기본 조건을 망가뜨리지 않았는지 본다. */
        boolean basicsRight() {
            CourseConditions e = wishCase.expected();
            return !failed() && Objects.equals(actual.startDate(), e.startDate()) && Objects.equals(actual.endDate(), e.endDate())
                    && Objects.equals(actual.people(), e.people()) && Objects.equals(actual.budget(), e.budget())
                    && Objects.equals(actual.region(), e.region());
        }

        boolean allRight() {
            return avoidRight() && paceRight() && fixedRight() && preferencesRight() && unsupportedRight() && basicsRight()
                    && mustsRight() && styleRight();
        }
    }

    public record Row(String version, List<Answer> answers) {

        double rate(Predicate<Answer> right) {
            return answers.isEmpty() ? 0 : 100.0 * answers.stream().filter(right).count() / answers.size();
        }

        long count(Predicate<Answer> hit) {
            return answers.stream().filter(hit).count();
        }
    }

    public record Report(int cases, List<Row> rows) {

        String toTable() {
            StringBuilder sb = new StringBuilder(String.format("== 희망사항 읽기: 문장 %d개%n", cases));
            sb.append("버전 | 전부 맞음(%) | 피할 취향(%) | 일정 밀도(%) | 고정 조건(%) | 선호(%) | 반영 못 함 안내(%) "
                    + "| 꼭 할 것·숙소(%) | 여행 스타일(%) | 기본 조건(%) | 싫다를 좋다로 읽음 | 실패 | 평균 토큰\n");
            for (Row row : rows) {
                sb.append(String.format("%s | %.1f | %.1f | %.1f | %.1f | %.1f | %.1f | %.1f | %.1f | %.1f | %d | %d | %.0f%n",
                        row.version(), row.rate(Answer::allRight), row.rate(Answer::avoidRight), row.rate(Answer::paceRight),
                        row.rate(Answer::fixedRight), row.rate(Answer::preferencesRight), row.rate(Answer::unsupportedRight),
                        row.rate(Answer::mustsRight), row.rate(Answer::styleRight), row.rate(Answer::basicsRight), row.count(Answer::dislikeAsLike),
                        row.count(Answer::failed),
                        row.answers().stream().mapToInt(Answer::tokens).average().orElse(0)));
            }
            sb.append("틀린 문장\n");
            for (Row row : rows) {
                row.answers().stream().filter(a -> !a.allRight()).forEach(a -> sb.append(String.format(
                        "  [%s] %s → %s%n", row.version(), a.wishCase().sentence(), a.failed() ? "실패" : describe(a))));
            }
            return sb.toString();
        }

        private static String describe(Answer a) {
            CourseConditions c = a.actual();
            return "선호" + c.preferences() + " 피함" + c.avoid() + " 밀도 " + c.pace() + " 고정" + c.fixedFields()
                    + " 안내" + a.unsupported() + " 꼭" + c.requiredActivities() + " 숙소 " + c.stayPolicy()
                    + " 유형" + c.productTypes() + " 스타일 " + c.travelStyle();
        }
    }

    public Report run(List<String> versions, List<WishCase> cases) {
        List<Row> rows = new ArrayList<>();
        for (String version : versions) {
            if (ParseEvaluator.RULE.equals(version)) {
                rows.add(new Row(version, cases.stream().map(this::rule).toList()));
                continue;
            }
            List<Answer> raw = new ArrayList<>();
            List<Answer> corrected = new ArrayList<>();
            for (WishCase c : cases) {
                ParseAttempt attempt = llmParser.parse(c.sentence(), c.baseDate(), version, null);
                ParseAttempt.Usage usage = attempt.usage();
                int tokens = usage == null ? 0 : usage.inputTokens() + usage.outputTokens();
                raw.add(new Answer(c, attempt.conditions(), attempt.unsupported(), tokens));
                CourseConditions fixed = attempt.conditions() == null ? null
                        : ConditionResolver.withRuleWishes(attempt.conditions(), ruleParser.parseConditions(c.sentence(), c.baseDate()));
                corrected.add(new Answer(c, fixed,
                        attempt.unsupported().isEmpty() ? RuleConditionParser.unsupported(c.sentence()) : attempt.unsupported(),
                        tokens));
            }
            rows.add(new Row(version, raw));
            rows.add(new Row(version + "+규칙 보정", corrected));
        }
        return new Report(cases.size(), rows);
    }

    private Answer rule(WishCase c) {
        CourseConditions parsed = ruleParser.parseConditions(c.sentence(), c.baseDate());
        return new Answer(c, parsed, RuleConditionParser.unsupported(c.sentence()), 0);
    }
}
