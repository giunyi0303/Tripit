package com.tripit.ai.log;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * ai_call_logs 한 행. 프롬프트 버전별 토큰·지연·성공률·폴백 비율을 비교하는 측정 인프라 (노션 8장).
 *
 * <p>success: LLM 결과를 그대로 썼는지. 캐시 적중이면 LLM을 부르지 않았으므로 cacheHit=true, 토큰 0.
 * 테이블에는 cache_hit 컬럼이 없어 model을 "cache"로 남긴다.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiCallLog {

    private Long id;
    private String requestId;
    private Long memberId;
    private CallType callType;
    private String promptVersion;
    private String model;
    private Integer inputTokens;
    private Integer outputTokens;
    private Integer latencyMs;
    private boolean success;
    private String validationError;
    private boolean fallback;
    private boolean cacheHit;
    private LocalDateTime createdAt;
}
