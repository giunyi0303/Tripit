package com.tripit.eval;

import com.tripit.ai.llm.LlmClient;
import com.tripit.ai.llm.LlmJson;
import com.tripit.ai.llm.LlmRequest;
import com.tripit.ai.llm.LlmResponse;
import java.time.LocalDate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 첫 답만 검증에 걸리도록 망가뜨린다. 다시 요청한 답은 그대로 돌려준다.
 * 실제 LLM이 검증에 걸리는 일이 드물어, 다시 요청하면 얼마나 고치는지 재려고 쓴다.
 */
class BrokenOutputClient implements LlmClient {

    private final LlmClient delegate;
    private final ObjectMapper objectMapper;
    private int count;

    BrokenOutputClient(LlmClient delegate, ObjectMapper objectMapper) {
        this.delegate = delegate;
        this.objectMapper = objectMapper;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        LlmResponse response = delegate.complete(request);
        if (request.correction() != null) {
            return response;
        }
        return new LlmResponse(corrupt(response.content(), count++ % 4), response.model(), response.inputTokens(),
                response.outputTokens(), response.latencyMs());
    }

    /** 뒤집힌 날짜, 문자열 인원, 잘린 JSON, 없는 지역을 번갈아 만든다. 날짜가 없으면 없는 지역으로 바꾼다. */
    private String corrupt(String content, int mode) {
        ObjectNode json;
        try {
            json = (ObjectNode) objectMapper.readTree(LlmJson.extractObject(content));
        } catch (JacksonException | IllegalArgumentException | ClassCastException e) {
            return content;
        }
        if (mode == 0 && json.path("startDate").isString() && json.path("endDate").isString()) {
            json.put("endDate", LocalDate.parse(json.path("startDate").asString()).minusDays(1).toString());
        } else if (mode == 1) {
            json.put("people", "두 명");
        } else if (mode == 2) {
            return content.substring(0, content.length() / 2);
        } else {
            json.put("region", "KOREA");
        }
        return json.toString();
    }
}
