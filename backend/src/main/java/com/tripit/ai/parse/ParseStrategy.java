package com.tripit.ai.parse;

/** LLM과 규칙 파서를 함께 쓰는 방식 (tripit.ai.parse.strategy). */
public enum ParseStrategy {
    /** LLM이 실패하면 규칙 파서 결과를 통째로 쓴다. */
    FULL_FALLBACK,
    /** 검증에 걸린 필드만 규칙 파서 값으로 바꾸고 나머지는 LLM 값을 쓴다. 답을 받지 못했으면 통째로 쓴다. */
    FIELD_MERGE,
    /** 규칙 파서가 확실하게 읽은 문장은 LLM을 부르지 않는다. 그 밖에는 FULL_FALLBACK과 같다. */
    RULE_FIRST
}
