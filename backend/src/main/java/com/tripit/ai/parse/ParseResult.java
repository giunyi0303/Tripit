package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;
import java.util.List;

/**
 * POST /api/courses/parse 응답.
 *
 * @param missingFields 서버가 계산한 빠진 필수 값. 있으면 프론트가 재질문한다.
 * @param fallback LLM이 실패해서 규칙 파서 값을 일부라도 쓴 경우 true
 */
public record ParseResult(CourseConditions conditions, List<String> missingFields, boolean fallback, String promptVersion) {

    public static ParseResult of(CourseConditions conditions, boolean fallback, String promptVersion) {
        return new ParseResult(conditions, conditions.missingFields(), fallback, promptVersion);
    }
}
