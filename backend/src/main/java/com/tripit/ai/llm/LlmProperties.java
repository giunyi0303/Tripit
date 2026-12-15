package com.tripit.ai.llm;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("tripit.llm")
public record LlmProperties(String provider, OpenAi openai, Mock mock, FaultInjection faultInjection) {

    public LlmProperties {
        provider = provider == null || provider.isBlank() ? "mock" : provider;
        openai = openai == null ? new OpenAi(null, null, null, true, null, null) : openai;
        mock = mock == null ? new Mock(null, 0.0) : mock;
        faultInjection = faultInjection == null ? new FaultInjection(0.0, null) : faultInjection;
    }

    public record OpenAi(String baseUrl, String apiKey, String model, boolean jsonMode,
                         String maxTokensParam, Duration connectTimeout) {

        public OpenAi {
            maxTokensParam = maxTokensParam == null || maxTokensParam.isBlank() ? "max_completion_tokens" : maxTokensParam;
            connectTimeout = connectTimeout == null ? Duration.ofSeconds(1) : connectTimeout;
        }
    }

    /**
     * @param hallucinationRate 추천 이유 생성에서 이 비율만큼 금액을 틀리게 만든다. 키 없이 사실 대조·템플릿 대체를 확인하는 용도
     */
    public record Mock(Duration latency, double hallucinationRate) {

        public Mock {
            latency = latency == null ? Duration.ZERO : latency;
        }
    }

    public record FaultInjection(double failureRate, List<FaultMode> modes) {

        public FaultInjection {
            modes = modes == null || modes.isEmpty() ? List.of(FaultMode.values()) : List.copyOf(modes);
        }
    }

    public enum FaultMode {
        TIMEOUT,
        HTTP_ERROR,
        INVALID_JSON
    }
}
