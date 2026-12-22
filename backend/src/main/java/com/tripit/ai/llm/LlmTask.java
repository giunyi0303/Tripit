package com.tripit.ai.llm;

/**
 * LLM에 시키는 일. 실제 API 호출에는 쓰이지 않고, Mock이 어떤 형식으로 답할지 고르는 데 쓴다.
 */
public enum LlmTask {
    /** 자연어 → 조건 JSON */
    PARSE,
    /** 이전 조건 + 후속 문장 → 바꿀 필드만 담은 JSON */
    EDIT,
    /** 코스 데이터 → 추천 이유 문장 */
    REASON,
    /** 매물 상품명 → 장소 검색어 */
    PLACE
}
