package com.tripit.ai.reason;

/**
 * 추천 이유를 어디서 만들었는지 (노션 12장 reasonSource).
 */
public enum ReasonSource {
    /** LLM이 만들고 사실 대조를 통과함 */
    LLM,
    /** LLM 실패나 사실 불일치로 템플릿 문장으로 대체함 */
    TEMPLATE
}
