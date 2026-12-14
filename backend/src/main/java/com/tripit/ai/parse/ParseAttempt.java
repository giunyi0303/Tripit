package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;

/**
 * 파서 한 번의 시도 결과. 실패하면 conditions가 null이고 errorType/errorDetail이 채워진다.
 *
 * @param usage LLM을 호출했다면 토큰, 지연 정보 (규칙 파서면 null)
 */
public record ParseAttempt(CourseConditions conditions, ErrorType errorType, String errorDetail, Usage usage) {

    public enum ErrorType {
        TIMEOUT,
        HTTP_ERROR,
        NETWORK_ERROR,
        EMPTY_RESPONSE,
        INJECTED_FAILURE,
        INVALID_JSON,
        SCHEMA_INVALID,
        BUSINESS_INVALID
    }

    public record Usage(String model, int inputTokens, int outputTokens, long latencyMs) {
    }

    public static ParseAttempt success(CourseConditions conditions, Usage usage) {
        return new ParseAttempt(conditions, null, null, usage);
    }

    public static ParseAttempt failure(ErrorType type, String detail, Usage usage) {
        return new ParseAttempt(null, type, detail, usage);
    }

    public boolean success() {
        return conditions != null;
    }

    /** ai_call_logs.validation_error 에 남길 문자열. */
    public String errorSummary() {
        if (errorType == null) {
            return null;
        }
        String s = errorType + (errorDetail == null ? "" : ": " + errorDetail);
        return s.length() > 500 ? s.substring(0, 500) : s;
    }
}
