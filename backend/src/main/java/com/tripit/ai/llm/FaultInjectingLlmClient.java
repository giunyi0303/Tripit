package com.tripit.ai.llm;

import java.util.List;
import java.util.random.RandomGenerator;

/**
 * 장애 주입 데코레이터. failure-rate 비율만큼 타임아웃, HTTP 오류, 깨진 JSON을 섞어 돌려준다.
 * "LLM 실패 30% 주입 시 추천 성공률" 지표(노션 8장)를 측정할 때 쓴다.
 */
public class FaultInjectingLlmClient implements LlmClient {

    private final LlmClient delegate;
    private final double failureRate;
    private final List<LlmProperties.FaultMode> modes;
    private final RandomGenerator random;

    public FaultInjectingLlmClient(LlmClient delegate, LlmProperties.FaultInjection props, RandomGenerator random) {
        this.delegate = delegate;
        this.failureRate = props.failureRate();
        this.modes = props.modes();
        this.random = random;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        if (random.nextDouble() >= failureRate) {
            return delegate.complete(request);
        }
        LlmProperties.FaultMode mode = modes.get(random.nextInt(modes.size()));
        return switch (mode) {
            case TIMEOUT -> throw new LlmException(LlmException.Kind.TIMEOUT,
                    "[주입] 타임아웃", request.timeout().toMillis());
            case HTTP_ERROR -> throw new LlmException(LlmException.Kind.HTTP_ERROR,
                    "[주입] HTTP 500", 0);
            case INVALID_JSON -> new LlmResponse("죄송하지만 조건을 이해하지 못했어요.", "fault-injection", 0, 0, 0);
        };
    }
}
