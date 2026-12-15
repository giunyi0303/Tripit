package com.tripit.ai.parse;

import com.tripit.condition.CourseConditions;
import java.util.List;

/**
 * POST /api/courses/parse 응답.
 *
 * @param missingFields 서버가 계산한 빠진 값. 비운 채로도 추천받을 수 있다.
 * @param nights 날짜 없이 말한 여행 길이(박). 말하지 않았거나 날짜를 모두 알면 null
 * @param fallback LLM이 실패해서 규칙 파서 값을 일부라도 쓴 경우 true
 * @param unsupported 알아들었지만 지금은 추천에 반영할 수 없는 희망사항 ("반려동물 동반" 등). 화면에 그대로 알린다
 */
public record ParseResult(CourseConditions conditions, List<String> missingFields, Integer nights, boolean fallback,
                          String promptVersion, List<String> unsupported) {

    public ParseResult {
        unsupported = unsupported == null ? List.of() : List.copyOf(unsupported);
    }

    public static ParseResult of(CourseConditions conditions, Integer nights, boolean fallback, String promptVersion) {
        return of(conditions, nights, fallback, promptVersion, List.of());
    }

    public static ParseResult of(CourseConditions conditions, Integer nights, boolean fallback, String promptVersion,
                                 List<String> unsupported) {
        return new ParseResult(conditions, conditions.missingFields(), conditions.nights() == null ? nights : null, fallback,
                promptVersion, unsupported);
    }
}
