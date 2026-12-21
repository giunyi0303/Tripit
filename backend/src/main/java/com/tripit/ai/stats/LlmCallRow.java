package com.tripit.ai.stats;

import com.tripit.ai.log.CallType;
import java.time.LocalDateTime;

/** 집계에 쓰는 ai_call_logs 한 행. createdAt은 UTC다. */
public record LlmCallRow(CallType callType, String promptVersion, String model, Integer inputTokens,
                         Integer outputTokens, Integer latencyMs, boolean success, String validationError,
                         boolean fallback, LocalDateTime createdAt) {

    /** 캐시 적중이나 규칙 파서로 끝나 LLM을 부르지 않은 호출인지 */
    boolean calledLlm() {
        return !"cache".equals(model) && !"rule".equals(model);
    }

    boolean cacheHit() {
        return "cache".equals(model);
    }

    /** validation_error의 앞부분(FACT_MISMATCH, TIMEOUT 등). 오류가 없으면 null */
    String errorCode() {
        if (validationError == null || validationError.isBlank()) {
            return null;
        }
        int colon = validationError.indexOf(':');
        return (colon < 0 ? validationError : validationError.substring(0, colon)).trim();
    }

    /** 추천 이유에 사실과 다른 내용(숫자, 상품명)이 들어가 검증에서 막힌 경우 */
    boolean hallucination() {
        return callType == CallType.REASON && "FACT_MISMATCH".equals(errorCode());
    }
}
