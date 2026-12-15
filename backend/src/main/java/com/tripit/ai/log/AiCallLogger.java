package com.tripit.ai.log;

import com.tripit.common.config.AsyncConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * ai_call_logs 기록. 응답 시간에 영향을 주지 않도록 비동기로 쓰고, 실패해도 요청은 그대로 진행한다.
 */
@Slf4j
@Component
public class AiCallLogger {

    private final AiCallLogMapper mapper;

    public AiCallLogger(AiCallLogMapper mapper) {
        this.mapper = mapper;
    }

    @Async(AsyncConfig.AI_LOG_EXECUTOR)
    public void record(AiCallLog callLog) {
        // model은 필수 컬럼이다. 캐시 적중과 응답을 받지 못한 호출은 모델명 대신 구분값을 남긴다
        if (callLog.isCacheHit()) {
            callLog.setModel("cache");
        } else if (callLog.getModel() == null) {
            callLog.setModel("unknown");
        }
        // ai_call_logs.member_id는 필수 컬럼이라 비회원 호출은 DB 대신 서버 로그에 남긴다
        if (callLog.getMemberId() == null) {
            log.info("비회원 AI 호출 requestId={} type={} model={} tokens={}/{} success={} fallback={}",
                    callLog.getRequestId(), callLog.getCallType(), callLog.getModel(),
                    callLog.getInputTokens(), callLog.getOutputTokens(), callLog.isSuccess(), callLog.isFallback());
            return;
        }
        try {
            mapper.insert(callLog);
        } catch (RuntimeException e) {
            log.warn("ai_call_logs 기록 실패 requestId={}", callLog.getRequestId(), e);
        }
    }
}
