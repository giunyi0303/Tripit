package com.tripit.ai.llm;

import java.time.Duration;

/**
 * @param jsonMode 공급사가 지원하면 JSON 객체만 출력하도록 강제한다.
 */
public record LlmRequest(LlmTask task, String systemPrompt, String userMessage, int maxOutputTokens, Duration timeout,
                         boolean jsonMode) {
}
