package com.tripit.ai.llm;

public record LlmResponse(String content, String model, int inputTokens, int outputTokens, long latencyMs) {
}
