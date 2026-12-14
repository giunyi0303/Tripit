package com.tripit.ai.reason;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 추천 이유 생성 설정 (노션 12장: 타임아웃 5초, 13장: 2문장 이내).
 */
@ConfigurationProperties("tripit.ai.reason")
public record ReasonProperties(String promptVersion, Duration timeout, int maxOutputTokens, int maxSentences,
                               int maxLength) {

    public ReasonProperties {
        promptVersion = promptVersion == null ? "reason_v1" : promptVersion;
        timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
        maxOutputTokens = maxOutputTokens <= 0 ? 300 : maxOutputTokens;
        maxSentences = maxSentences <= 0 ? 2 : maxSentences;
        maxLength = maxLength <= 0 ? 200 : maxLength;
    }

    public static ReasonProperties defaults() {
        return new ReasonProperties(null, null, 0, 0, 0);
    }
}
