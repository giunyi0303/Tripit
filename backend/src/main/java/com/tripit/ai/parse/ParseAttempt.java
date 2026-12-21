package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;
import java.util.List;
import tools.jackson.databind.node.ObjectNode;

/**
 * 파서 한 번의 시도 결과. 실패하면 conditions가 null이고 errorType/errorDetail이 채워진다.
 *
 * @param usage LLM을 호출했다면 토큰, 지연 정보 (규칙 파서면 null)
 * @param rawOutput 검증에 걸린 LLM 답. 다시 요청할 때 보여 준다. 호출이 실패했거나 성공했으면 null
 * @param validFields 검증에 걸린 답에서 통과한 조건 필드. JSON으로 읽지 못했으면 null
 * @param unsupported LLM이 반영하지 못한 말이라고 돌려준 희망사항 (parse_v3부터)
 */
public record ParseAttempt(CourseConditions conditions, ErrorType errorType, String errorDetail, Usage usage,
                           String rawOutput, ObjectNode validFields, List<String> unsupported) {

    public ParseAttempt {
        unsupported = unsupported == null ? List.of() : List.copyOf(unsupported);
    }

    public enum ErrorType {
        TIMEOUT,
        HTTP_ERROR,
        NETWORK_ERROR,
        EMPTY_RESPONSE,
        INVALID_RESPONSE,
        INJECTED_FAILURE,
        INVALID_JSON,
        SCHEMA_INVALID,
        BUSINESS_INVALID
    }

    public record Usage(String model, int inputTokens, int outputTokens, long latencyMs) {
    }

    public static ParseAttempt success(CourseConditions conditions, Usage usage) {
        return new ParseAttempt(conditions, null, null, usage, null, null, null);
    }

    public static ParseAttempt success(CourseConditions conditions, Usage usage, List<String> unsupported) {
        return new ParseAttempt(conditions, null, null, usage, null, null, unsupported);
    }

    public static ParseAttempt failure(ErrorType type, String detail, Usage usage) {
        return new ParseAttempt(null, type, detail, usage, null, null, null);
    }

    public static ParseAttempt rejected(ErrorType type, String detail, Usage usage, String rawOutput,
                                        ObjectNode validFields) {
        return new ParseAttempt(null, type, detail, usage, rawOutput, validFields, null);
    }

    /** 답은 받았지만 검증에 걸렸는지. 시간 초과나 HTTP 오류는 고칠 답이 없어 해당하지 않는다. */
    public boolean rejected() {
        return rawOutput != null;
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
