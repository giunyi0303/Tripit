package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * LLM 결과와 규칙 파서 결과 중 무엇을 쓸지 정한다. 실제 서비스와 측정이 같은 코드를 쓴다.
 */
@Component
public class ConditionResolver {

    private static final List<String> DATES = List.of("startDate", "endDate");

    private final RuleConditionParser ruleParser;
    private final RuleConditionEditor ruleEditor;
    private final RuleCertainty certainty;
    private final ConditionValidator validator;
    private final ObjectMapper objectMapper;

    public ConditionResolver(RuleConditionParser ruleParser, RuleConditionEditor ruleEditor, RuleCertainty certainty,
                             ConditionValidator validator, ObjectMapper objectMapper) {
        this.ruleParser = ruleParser;
        this.ruleEditor = ruleEditor;
        this.certainty = certainty;
        this.validator = validator;
        this.objectMapper = objectMapper;
    }

    /** 최종 조건을 어디서 얻었는지. */
    public enum Source {
        LLM,
        /** 규칙 파서만으로 충분해 LLM을 부르지 않음 */
        RULE_ONLY,
        /** LLM 값과 규칙 파서 값을 섞음 */
        MERGED,
        /** LLM이 실패해 규칙 파서 결과를 씀 */
        RULE_FALLBACK
    }

    /**
     * @param attempts LLM을 부른 순서대로의 결과. 부르지 않았으면 비어 있다
     * @param unsupported 반영하지 못한 희망사항. LLM이 답했으면 LLM의 것, 아니면 규칙으로 찾은 것
     */
    public record Resolution(CourseConditions conditions, Source source, List<ParseAttempt> attempts,
                             List<String> unsupported) {

        Resolution(CourseConditions conditions, Source source, List<ParseAttempt> attempts) {
            this(conditions, source, attempts, List.of());
        }

        public boolean fallback() {
            return source == Source.MERGED || source == Source.RULE_FALLBACK;
        }
    }

    /**
     * LLM 답에 규칙으로 찾은 희망사항을 더한다. parse_v2와 고치는 말의 출력 형식에는 희망사항 칸이 없고,
     * parse_v3도 놓칠 수 있어서다. 싫다고 한 취향은 선호에서 뺀다 ("등산은 싫어"가 선호 산이 되지 않게).
     * 규칙이 좋다고 읽은 취향은 LLM이 피할 것에 넣었어도 뺀다 ("바다는 좋은데 서핑은 싫어"에서 바다를 빼지 않게).
     */
    public static CourseConditions withRuleWishes(CourseConditions llm, CourseConditions rule) {
        Set<String> avoid = new LinkedHashSet<>(llm.avoid());
        Set<String> liked = new LinkedHashSet<>(llm.preferences());
        for (String tag : rule.preferences()) {
            if (avoid.remove(tag)) {
                liked.add(tag);
            }
        }
        avoid.addAll(rule.avoid());
        Set<String> required = new LinkedHashSet<>(llm.requiredActivities());
        required.addAll(rule.requiredActivities());
        required.removeAll(avoid);
        Set<String> fixed = new LinkedHashSet<>(llm.fixedFields());
        fixed.addAll(rule.fixedFields());
        List<String> preferences = liked.stream().filter(tag -> !avoid.contains(tag)).toList();
        return new CourseConditions(llm.startDate(), llm.endDate(), llm.people(), llm.budget(), llm.region(),
                llm.productTypes(), preferences, llm.flexibleDays(), List.copyOf(avoid),
                llm.pace() != null ? llm.pace() : rule.pace(), List.copyOf(fixed), List.copyOf(required),
                llm.stayPolicy() != null ? llm.stayPolicy() : rule.stayPolicy(),
                llm.travelStyle() != null ? llm.travelStyle() : rule.travelStyle());
    }

    public Resolution resolve(String sentence, LocalDate today, ParseStrategy strategy, Supplier<List<ParseAttempt>> llm) {
        return resolve(sentence, today, null, strategy, llm);
    }

    /**
     * @param previous 이어서 고칠 이전 조건. 새 문장이면 null
     * @param llm LLM 호출. 필요할 때만 한 번 실행한다
     */
    public Resolution resolve(String sentence, LocalDate today, CourseConditions previous, ParseStrategy strategy,
                              Supplier<List<ParseAttempt>> llm) {
        // 고치는 말은 짧고 앞뒤를 함께 읽어야 해서 규칙만으로 확실하다고 보지 않는다
        if (strategy == ParseStrategy.RULE_FIRST && previous == null) {
            CourseConditions rule = ruleParser.parseConditions(sentence, today);
            if (certainty.isCertain(sentence, rule, today)) {
                return new Resolution(rule, Source.RULE_ONLY, List.of(), RuleConditionParser.unsupported(sentence));
            }
        }
        List<ParseAttempt> attempts = llm.get();
        ParseAttempt last = attempts.get(attempts.size() - 1);
        List<String> ruleUnsupported = RuleConditionParser.unsupported(sentence);
        CourseConditions rule = previous == null ? ruleParser.parseConditions(sentence, today)
                : ruleEditor.edit(sentence, today, previous);
        if (last.success()) {
            return new Resolution(withRuleWishes(last.conditions(), rule), Source.LLM, attempts,
                    last.unsupported().isEmpty() ? ruleUnsupported : last.unsupported());
        }
        if (strategy == ParseStrategy.FIELD_MERGE) {
            // 다시 요청한 호출이 시간 초과여도 첫 답의 통과한 필드는 쓸 수 있다
            for (int i = attempts.size() - 1; i >= 0; i--) {
                ObjectNode valid = attempts.get(i).validFields();
                if (valid != null && !valid.isEmpty()) {
                    return new Resolution(merge(valid, rule, today), Source.MERGED, attempts, ruleUnsupported);
                }
            }
        }
        return new Resolution(rule, Source.RULE_FALLBACK, attempts, ruleUnsupported);
    }

    private CourseConditions merge(ObjectNode valid, CourseConditions rule, LocalDate today) {
        CourseConditions merged = overlay(valid, rule);
        // 스키마에 걸린 답은 업무 규칙을 아직 검사하지 않았고, 합친 값끼리 어긋날 수도 있다
        Set<String> wrong = validator.invalidFields(merged, today);
        if (wrong.isEmpty()) {
            return merged;
        }
        ObjectNode rest = valid.deepCopy();
        rest.remove(wrong);
        return overlay(rest, rule);
    }

    /** 시작일과 종료일은 함께 정해지므로 한쪽만 LLM 값이면 둘 다 규칙 파서 값을 쓴다. */
    private CourseConditions overlay(ObjectNode valid, CourseConditions rule) {
        ObjectNode json = objectMapper.valueToTree(rule);
        boolean bothDates = DATES.stream().allMatch(valid::has);
        for (Map.Entry<String, JsonNode> field : valid.properties()) {
            if (bothDates || !DATES.contains(field.getKey())) {
                json.set(field.getKey(), field.getValue());
            }
        }
        return objectMapper.treeToValue(json, CourseConditions.class);
    }
}
