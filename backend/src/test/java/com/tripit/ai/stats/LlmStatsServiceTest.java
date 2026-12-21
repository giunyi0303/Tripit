package com.tripit.ai.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.ai.log.CallType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class LlmStatsServiceTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    // UTC 15:30은 한국 시간으로 다음 날 00:30이다
    private static final LocalDateTime DAY1 = LocalDateTime.of(2026, 12, 13, 15, 30);

    private static LlmCallRow row(CallType type, String version, String model, Integer latency, boolean success,
                                  String error, boolean fallback, LocalDateTime at) {
        return new LlmCallRow(type, version, model, 100, 20, latency, success, error, fallback, at);
    }

    private final List<LlmCallRow> rows = List.of(
            row(CallType.PARSE, "parse_v2", "gpt", 1000, true, null, false, DAY1),
            row(CallType.PARSE, "parse_v2", "gpt", 3000, false, "TIMEOUT: I/O error", true, DAY1),
            row(CallType.PARSE, "parse_v2", "rule", 5, true, null, false, DAY1.plusDays(1)),
            row(CallType.REASON, "reason_v2", "gpt", 2000, true, null, false, DAY1.plusDays(1)),
            row(CallType.REASON, "reason_v2", "gpt", 4000, false, "FACT_MISMATCH: 할인율", true, DAY1.plusDays(1)),
            row(CallType.REASON, "reason_v2", "cache", 0, true, null, false, DAY1.plusDays(1)));

    @Test
    void 폴백률_할루시네이션_응답시간_캐시_적중률을_계산한다() {
        LlmStats stats = LlmStatsService.summarize(7, false, rows, SEOUL);
        LlmStats.Summary s = stats.summary();

        assertThat(s.calls()).isEqualTo(6);
        assertThat(s.llmCalls()).isEqualTo(4);
        assertThat(s.ruleResolved()).isEqualTo(1);
        assertThat(s.cacheHits()).isEqualTo(1);
        assertThat(s.fallbackRate()).isEqualTo(2 / 6.0);
        assertThat(s.llmSuccessRate()).isEqualTo(0.5);
        assertThat(s.hallucinations()).isEqualTo(1);
        assertThat(s.hallucinationRate()).isEqualTo(0.5);
        // 캐시와 규칙 파서는 응답시간 평균에서 뺀다
        assertThat(s.avgLatencyMs()).isEqualTo(2500);
        assertThat(s.p95LatencyMs()).isEqualTo(4000);
        assertThat(s.cacheHitRate()).isEqualTo(1 / 5.0);
        assertThat(s.inputTokens()).isEqualTo(600);
    }

    @Test
    void 버전별_날짜별_오류별로_나눈다() {
        LlmStats stats = LlmStatsService.summarize(0, false, rows, SEOUL);

        assertThat(stats.byType()).extracting(LlmStats.TypeStat::callType).containsExactly("PARSE", "REASON");
        assertThat(stats.byVersion()).extracting(LlmStats.VersionStat::promptVersion).containsExactly("parse_v2", "reason_v2");
        assertThat(stats.byVersion().get(1).hallucinations()).isEqualTo(1);
        assertThat(stats.byDay()).extracting(LlmStats.DayStat::date)
                .containsExactly(LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 15));
        assertThat(stats.byDay().get(0).fallbacks()).isEqualTo(1);
        assertThat(stats.errors()).extracting(LlmStats.ErrorStat::code).containsExactly("FACT_MISMATCH", "TIMEOUT");
    }

    @Test
    void 기록이_없으면_비율은_null이다() {
        LlmStats.Summary s = LlmStatsService.summarize(1, false, List.of(), SEOUL).summary();

        assertThat(s.calls()).isZero();
        assertThat(s.fallbackRate()).isNull();
        assertThat(s.avgLatencyMs()).isNull();
        assertThat(s.cacheHitRate()).isNull();
    }
}
