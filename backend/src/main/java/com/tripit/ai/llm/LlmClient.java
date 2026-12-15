package com.tripit.ai.llm;

/**
 * LLM 공급사 추상화. 파서, 로그, 평가 코드는 이 인터페이스만 본다.
 */
public interface LlmClient {

    /**
     * @throws LlmException 타임아웃, HTTP 오류, 빈 응답 등 호출 자체가 실패한 경우
     */
    LlmResponse complete(LlmRequest request);
}
