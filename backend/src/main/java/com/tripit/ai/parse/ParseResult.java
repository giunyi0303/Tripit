package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;
import java.util.List;

/**
 * POST /api/courses/parse 응답.
 *
 * @param missingFields 서버가 계산한 빠진 값. 비운 채로도 추천받을 수 있다.
 * @param nights 날짜 없이 말한 여행 길이(박). 말하지 않았거나 날짜를 모두 알면 null
 * @param fallback LLM이 실패해서 규칙 파서 값을 일부라도 쓴 경우 true
 */
public record ParseResult(CourseConditions conditions, List<String> missingFields, Integer nights, boolean fallback,
                          String promptVersion) {

    public static ParseResult of(CourseConditions conditions, Integer nights, boolean fallback, String promptVersion) {
        return new ParseResult(conditions, conditions.missingFields(), conditions.nights() == null ? nights : null, fallback, promptVersion);
    }
}
