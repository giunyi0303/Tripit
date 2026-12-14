package com.tripit.ai.llm;

import java.time.Duration;

/**
 * @param jsonMode 공급사가 지원하면 JSON 객체만 출력하도록 강제한다.
 * @param correction 검증에 걸린 답을 고쳐 달라고 다시 요청할 때만 있다. 첫 요청이면 null
 */
public record LlmRequest(LlmTask task, String systemPrompt, String userMessage, int maxOutputTokens, Duration timeout,
                         boolean jsonMode, Correction correction) {

    public LlmRequest(LlmTask task, String systemPrompt, String userMessage, int maxOutputTokens, Duration timeout,
                      boolean jsonMode) {
        this(task, systemPrompt, userMessage, maxOutputTokens, timeout, jsonMode, null);
    }

    /** 이전 답과 무엇이 틀렸는지를 대화에 이어 붙인다. */
    public record Correction(String previousOutput, String feedback) {
    }
}
