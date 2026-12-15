package com.tripit.eval;

import com.tripit.condition.CourseConditions;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 한 방법(규칙 파서 또는 프롬프트 버전)으로 문장을 변환한 결과와 정확도. */
public record ParseReport(String version, List<CaseResult> results) {

    private static final Map<String, Function<CourseConditions, Object>> FIELDS = new LinkedHashMap<>();

    static {
        FIELDS.put("startDate", CourseConditions::startDate);
        FIELDS.put("endDate", CourseConditions::endDate);
        FIELDS.put("people", CourseConditions::people);
        FIELDS.put("budget", CourseConditions::budget);
        FIELDS.put("region", CourseConditions::region);
        // 목록은 순서를 따지지 않는다
        FIELDS.put("productTypes", c -> new HashSet<>(c.productTypes()));
        FIELDS.put("preferences", c -> new HashSet<>(c.preferences()));
        FIELDS.put("flexibleDays", CourseConditions::flexibleDays);
    }

    /**
     * @param actual LLM이 실패했으면 null. 모든 필드를 틀린 것으로 센다
     */
    public record CaseResult(EvalCase evalCase, CourseConditions actual, String error, long latencyMs, int tokens) {

        List<String> wrongFields() {
            return ParseReport.wrongFields(evalCase.expected(), actual);
        }

        int correctFields() {
            return FIELDS.size() - wrongFields().size();
        }
    }

    static int fieldCount() {
        return FIELDS.size();
    }

    static List<String> wrongFields(CourseConditions expected, CourseConditions actual) {
        return FIELDS.entrySet().stream()
                .filter(f -> actual == null || !Objects.equals(f.getValue().apply(expected), f.getValue().apply(actual)))
                .map(Map.Entry::getKey)
                .toList();
    }

    double fieldAccuracy() {
        return results.stream().mapToDouble(r -> (double) r.correctFields() / FIELDS.size()).average().orElse(0);
    }

    double exactRate() {
        return results.stream().mapToInt(r -> r.wrongFields().isEmpty() ? 1 : 0).average().orElse(0);
    }

    String toTable() {
        StringBuilder sb = new StringBuilder(String.format("== 문장 변환: %s (%d문장)%n", version, results.size()));
        for (String field : FIELDS.keySet()) {
            long correct = results.stream().filter(r -> !r.wrongFields().contains(field)).count();
            sb.append(String.format("%-14s %5.1f%%%n", field, 100.0 * correct / results.size()));
        }
        sb.append(String.format("필드 전체 %.1f%%, 완전 일치 %.1f%%, LLM 실패 %d건, 평균 %dms, 평균 %d토큰%n",
                100 * fieldAccuracy(), 100 * exactRate(), results.stream().filter(r -> r.error() != null).count(),
                Math.round(results.stream().mapToLong(CaseResult::latencyMs).average().orElse(0)),
                Math.round(results.stream().mapToInt(CaseResult::tokens).average().orElse(0))));
        results.stream()
                .collect(Collectors.groupingBy(r -> r.evalCase().source(), LinkedHashMap::new, Collectors.toList()))
                .forEach((source, group) -> {
                    ParseReport part = new ParseReport(version, group);
                    sb.append(String.format("  출처 %s %d문장: 필드 %.1f%%, 완전 일치 %.1f%%%n",
                            source, group.size(), 100 * part.fieldAccuracy(), 100 * part.exactRate()));
                });
        for (CaseResult r : results) {
            if (!r.wrongFields().isEmpty()) {
                sb.append(String.format("  틀림 %s | %s | %s%n", r.evalCase().sentence(), r.wrongFields(),
                        r.error() == null ? r.actual() : r.error()));
            }
        }
        return sb.toString();
    }
}
