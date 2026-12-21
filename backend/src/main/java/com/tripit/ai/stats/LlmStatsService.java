package com.tripit.ai.stats;

import com.tripit.ai.log.CallType;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** ai_call_logs를 읽어 LLM 지표를 계산한다. LLM은 부르지 않는다. */
@Service
public class LlmStatsService {

    private final LlmStatsMapper mapper;
    private final Clock clock;

    public LlmStatsService(LlmStatsMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    /** @param days 최근 며칠(오늘 포함, 한국 날짜 기준). 0이면 전체 */
    public LlmStats stats(int days, boolean includeMock) {
        ZoneId zone = clock.getZone();
        LocalDateTime from = days <= 0 ? null : LocalDate.now(clock).minusDays(days - 1L)
                .atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        return summarize(days, includeMock, mapper.findCalls(from, includeMock), zone);
    }

    static LlmStats summarize(int days, boolean includeMock, List<LlmCallRow> rows, ZoneId zone) {
        List<LlmStats.TypeStat> byType = new ArrayList<>();
        for (CallType type : CallType.values()) {
            List<LlmCallRow> ofType = rows.stream().filter(r -> r.callType() == type).toList();
            if (!ofType.isEmpty()) {
                byType.add(new LlmStats.TypeStat(type.name(), summary(ofType)));
            }
        }
        return new LlmStats(days, includeMock, summary(rows), byType, byVersion(rows), byDay(rows, zone), errors(rows));
    }

    static LlmStats.Summary summary(List<LlmCallRow> rows) {
        List<LlmCallRow> llm = rows.stream().filter(LlmCallRow::calledLlm).toList();
        int cacheHits = (int) rows.stream().filter(LlmCallRow::cacheHit).count();
        int ruleResolved = (int) rows.stream().filter(r -> "rule".equals(r.model())).count();
        int fallbacks = (int) rows.stream().filter(LlmCallRow::fallback).count();
        int hallucinations = (int) rows.stream().filter(LlmCallRow::hallucination).count();
        int reasonLlm = (int) llm.stream().filter(r -> r.callType() == CallType.REASON).count();
        List<Integer> latencies = llm.stream().map(LlmCallRow::latencyMs).filter(Objects::nonNull).sorted().toList();
        return new LlmStats.Summary(rows.size(), llm.size(), ruleResolved, cacheHits, fallbacks,
                rate(fallbacks, rows.size()), rate(llm.stream().filter(LlmCallRow::success).count(), llm.size()),
                hallucinations, rate(hallucinations, reasonLlm), average(latencies), percentile(latencies, 0.95),
                rate(cacheHits, cacheHits + llm.size()),
                rows.stream().map(LlmCallRow::inputTokens).filter(Objects::nonNull).mapToLong(Integer::longValue).sum(),
                rows.stream().map(LlmCallRow::outputTokens).filter(Objects::nonNull).mapToLong(Integer::longValue).sum());
    }

    private static List<LlmStats.VersionStat> byVersion(List<LlmCallRow> rows) {
        Map<String, List<LlmCallRow>> groups = rows.stream().collect(Collectors.groupingBy(
                r -> r.callType() + "|" + r.promptVersion(), LinkedHashMap::new, Collectors.toList()));
        return groups.values().stream()
                .map(group -> {
                    List<LlmCallRow> llm = group.stream().filter(LlmCallRow::calledLlm).toList();
                    return new LlmStats.VersionStat(group.get(0).callType().name(), group.get(0).promptVersion(),
                            group.size(), rate(llm.stream().filter(LlmCallRow::success).count(), llm.size()),
                            rate(group.stream().filter(LlmCallRow::fallback).count(), group.size()),
                            (int) group.stream().filter(LlmCallRow::hallucination).count(),
                            average(llm.stream().map(LlmCallRow::latencyMs).filter(Objects::nonNull).toList()),
                            average(llm.stream().map(LlmCallRow::inputTokens).filter(Objects::nonNull).toList()),
                            average(llm.stream().map(LlmCallRow::outputTokens).filter(Objects::nonNull).toList()));
                })
                .sorted(Comparator.comparing(LlmStats.VersionStat::callType).thenComparing(LlmStats.VersionStat::promptVersion))
                .toList();
    }

    private static List<LlmStats.DayStat> byDay(List<LlmCallRow> rows, ZoneId zone) {
        Map<LocalDate, List<LlmCallRow>> days = rows.stream().collect(Collectors.groupingBy(
                r -> r.createdAt().atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDate(),
                TreeMap::new, Collectors.toList()));
        return days.entrySet().stream()
                .map(e -> new LlmStats.DayStat(e.getKey(), e.getValue().size(),
                        (int) e.getValue().stream().filter(LlmCallRow::fallback).count(),
                        (int) e.getValue().stream().filter(r -> r.errorCode() != null).count()))
                .toList();
    }

    private static List<LlmStats.ErrorStat> errors(List<LlmCallRow> rows) {
        return rows.stream().map(LlmCallRow::errorCode).filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .map(e -> new LlmStats.ErrorStat(e.getKey(), e.getValue().intValue()))
                .toList();
    }

    private static Double rate(long part, long whole) {
        return whole == 0 ? null : (double) part / whole;
    }

    private static Integer average(List<Integer> values) {
        return values.isEmpty() ? null : (int) Math.round(values.stream().mapToInt(Integer::intValue).average().orElse(0));
    }

    private static Integer percentile(List<Integer> sorted, double p) {
        return sorted.isEmpty() ? null : sorted.get((int) Math.ceil(p * sorted.size()) - 1);
    }
}
