package com.tripit.ai.stats;

import java.time.LocalDate;
import java.util.List;

/**
 * LLM 지표 대시보드 응답. 비율은 0~1이고, 분모가 0이면 null이다.
 *
 * @param days 최근 며칠 기록인지. 0이면 전체
 * @param summary 전체 요약
 * @param byType 문장 변환(PARSE)과 추천 이유(REASON)별 요약
 * @param byVersion 호출 종류와 프롬프트 버전별 비교
 * @param byDay 한국 날짜별 호출 수
 * @param errors 검증·호출 실패 원인별 횟수. 많은 순
 */
public record LlmStats(int days, boolean includeMock, Summary summary, List<TypeStat> byType,
                       List<VersionStat> byVersion, List<DayStat> byDay, List<ErrorStat> errors) {

    /**
     * @param calls 기록된 호출 수 (캐시 적중과 규칙 파서 처리 포함)
     * @param llmCalls 실제로 LLM을 부른 호출 수
     * @param ruleResolved 규칙 파서가 확실해서 LLM을 부르지 않은 문장 변환 수
     * @param cacheHits 캐시에서 바로 돌려준 수
     * @param fallbacks LLM 답을 쓰지 못해 규칙 파서나 기본 문장으로 대신한 수
     * @param fallbackRate fallbacks / calls
     * @param llmSuccessRate LLM 답이 검증을 통과한 비율 (llmCalls 기준)
     * @param hallucinations 추천 이유에서 사실과 다른 내용이 검증에 걸린 수
     * @param hallucinationRate hallucinations / 추천 이유 LLM 호출 수
     * @param avgLatencyMs LLM 호출 평균 응답시간
     * @param p95LatencyMs LLM 호출 95번째 백분위 응답시간
     * @param cacheHitRate cacheHits / (cacheHits + llmCalls)
     * @param inputTokens 입력 토큰 합계
     * @param outputTokens 출력 토큰 합계
     */
    public record Summary(int calls, int llmCalls, int ruleResolved, int cacheHits, int fallbacks, Double fallbackRate,
                          Double llmSuccessRate, int hallucinations, Double hallucinationRate, Integer avgLatencyMs,
                          Integer p95LatencyMs, Double cacheHitRate, long inputTokens, long outputTokens) {
    }

    public record TypeStat(String callType, Summary summary) {
    }

    public record VersionStat(String callType, String promptVersion, int calls, Double llmSuccessRate,
                              Double fallbackRate, int hallucinations, Integer avgLatencyMs,
                              Integer avgInputTokens, Integer avgOutputTokens) {
    }

    public record DayStat(LocalDate date, int calls, int fallbacks, int failures) {
    }

    public record ErrorStat(String code, int count) {
    }
}
