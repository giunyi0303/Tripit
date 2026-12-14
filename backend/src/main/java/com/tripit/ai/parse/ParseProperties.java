package com.tripit.ai.parse;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("tripit.ai.parse")
public record ParseProperties(String promptVersion, Duration timeout, int maxOutputTokens, Cache cache) {

    public ParseProperties {
        promptVersion = promptVersion == null ? "parse_v2" : promptVersion;
        timeout = timeout == null ? Duration.ofSeconds(3) : timeout;
        maxOutputTokens = maxOutputTokens <= 0 ? 1000 : maxOutputTokens;
        cache = cache == null ? new Cache(Duration.ofHours(24), 10_000) : cache;
    }

    public record Cache(Duration ttl, long maxSize) {
    }
}
