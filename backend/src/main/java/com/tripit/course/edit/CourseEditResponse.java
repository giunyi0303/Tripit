package com.tripit.course.edit;

import com.tripit.course.dto.CourseDto;

/**
 * @param replacedProductId 뺀 매물
 * @param message 무엇을 무엇으로 바꿨는지. 예: "2번 코스의 숙박권을 「A」에서 「B」로 바꿨어요 (12만 원 → 9만 원)"
 * @param reason 바뀐 코스의 추천 이유. LLM을 다시 부르지 않고 템플릿으로 만든다
 */
public record CourseEditResponse(int rank, long replacedProductId, String message, CourseDto course, String reason) {
}
