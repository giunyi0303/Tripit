package com.tripit.ai.parse;

import java.time.LocalDate;

/**
 * 자연어 문장 → 조건 JSON. LLM 구현과 규칙 기반 구현이 있다.
 */
public interface ConditionParser {

    /**
     * @param today 상대 날짜(내일, 다음 주 금요일 등)를 해석할 기준일
     */
    ParseAttempt parse(String sentence, LocalDate today);
}
