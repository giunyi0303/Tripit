package com.tripit.ai.parse;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param timeout 다시 요청하는 시간까지 포함한 전체 제한
 * @param strategy LLM과 규칙 파서를 함께 쓰는 방식
 * @param editPromptVersion 이전 조건에 이어서 고칠 때 쓰는 프롬프트
 * @param retryMinTime 남은 시간이 이보다 짧으면 다시 요청하지 않는다
 */
@ConfigurationProperties("tripit.ai.parse")
public record ParseProperties(String promptVersion, Duration timeout, int maxOutputTokens, Cache cache,
                              String retryPromptVersion, Duration retryMinTime, ParseStrategy strategy, String editPromptVersion) {

    public ParseProperties {
        promptVersion = promptVersion == null ? "parse_v2" : promptVersion;
        timeout = timeout == null ? Duration.ofSeconds(3) : timeout;
        maxOutputTokens = maxOutputTokens <= 0 ? 1000 : maxOutputTokens;
        cache = cache == null ? new Cache(Duration.ofHours(24), 10_000) : cache;
        retryPromptVersion = retryPromptVersion == null ? "parse_retry_v1" : retryPromptVersion;
        retryMinTime = retryMinTime == null ? Duration.ofMillis(1500) : retryMinTime;
        editPromptVersion = editPromptVersion == null ? "parse_edit_v1" : editPromptVersion;
        strategy = strategy == null ? ParseStrategy.FULL_FALLBACK : strategy;
    }

    public record Cache(Duration ttl, long maxSize) {
    }
}
