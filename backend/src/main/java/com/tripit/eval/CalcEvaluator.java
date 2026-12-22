package com.tripit.eval;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 날짜와 금액 계산이 들어간 문장(eval/calc_cases.jsonl)으로 프롬프트 버전을 비교한다. 문장의 source가 금액 기준(1박당, 1인당, 총액)이다.
 * LLM 답이 매번 조금씩 달라 여러 번 잰다. 회차마다 맞은 비율을 함께 보여 줘 차이가 그 흔들림보다 큰지 볼 수 있게 한다.
 */
@Component
public class CalcEvaluator {

    private final ParseEvaluator parseEvaluator;

    public CalcEvaluator(ParseEvaluator parseEvaluator) {
        this.parseEvaluator = parseEvaluator;
    }

    /** @param rounds 버전별로 회차마다의 결과. 규칙 파서는 늘 같은 답이라 한 번만 잰다 */
    public record Report(int cases, Map<String, List<ParseReport>> rounds) {

        double budgetRate(String version, String source) {
            List<ParseReport.CaseResult> results = rounds.get(version).stream().flatMap(r -> r.results().stream())
                    .filter(r -> source == null || r.evalCase().source().equals(source)).toList();
            return results.stream().mapToInt(r -> r.wrongFields().contains("budget") ? 0 : 1).average().orElse(0);
        }

        String toTable() {
            StringBuilder sb = new StringBuilder(String.format("== 날짜·금액 계산: 문장 %d개%n", cases));
            rounds.forEach((version, reports) -> {
                Map<String, Long> bySource = reports.get(0).results().stream()
                        .collect(Collectors.groupingBy(r -> r.evalCase().source(), LinkedHashMap::new, Collectors.counting()));
                sb.append(String.format("%s | 예산 %.1f%% | 완전 일치 %.1f%% (회차별 %s) |", version,
                        100 * budgetRate(version, null), 100 * reports.stream().mapToDouble(ParseReport::exactRate).average().orElse(0),
                        reports.stream().map(r -> String.format("%.1f", 100 * r.exactRate())).collect(Collectors.joining(", "))));
                bySource.forEach((source, count) -> sb.append(String.format(" %s(%d문장) 예산 %.1f%%", source, count,
                        100 * budgetRate(version, source))));
                sb.append('\n');
            });
            rounds.values().forEach(reports -> reports.forEach(r -> sb.append(r.toTable())));
            return sb.toString();
        }
    }

    public Report run(List<String> versions, List<EvalCase> cases, int repeat) {
        Map<String, List<ParseReport>> rounds = new LinkedHashMap<>();
        for (String version : versions) {
            List<ParseReport> reports = new ArrayList<>();
            for (int i = 0; i < (ParseEvaluator.RULE.equals(version) ? 1 : repeat); i++) {
                reports.add(parseEvaluator.run(version, cases));
            }
            rounds.put(version, reports);
        }
        return new Report(cases.size(), rounds);
    }
}
