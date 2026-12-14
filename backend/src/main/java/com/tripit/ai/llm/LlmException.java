package com.tripit.ai.llm;

public class LlmException extends RuntimeException {

    public enum Kind {
        TIMEOUT,
        HTTP_ERROR,
        NETWORK_ERROR,
        EMPTY_RESPONSE,
        /** 응답 본문을 JSON으로 읽을 수 없음 */
        INVALID_RESPONSE,
        INJECTED_FAILURE
    }

    private final Kind kind;
    private final long latencyMs;

    public LlmException(Kind kind, String message, long latencyMs) {
        super(message);
        this.kind = kind;
        this.latencyMs = latencyMs;
    }

    public LlmException(Kind kind, String message, long latencyMs, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.latencyMs = latencyMs;
    }

    public Kind kind() {
        return kind;
    }

    public long latencyMs() {
        return latencyMs;
    }
}
