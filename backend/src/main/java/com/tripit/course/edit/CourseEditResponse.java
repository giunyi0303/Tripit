package com.tripit.course.edit;

import com.tripit.course.dto.CourseDto;

/**
 * @param replacedProductId 뺀 매물
 * @param message 무엇을 무엇으로 바꿨는지. 예: "2번 코스의 숙박권을 「A」에서 「B」로 바꿨어요 (12만 원 → 9만 원)"
 * @param reason 바뀐 코스의 추천 이유. LLM을 다시 부르지 않고 템플릿으로 만든다
 * @param action 한 일 (REPLACE, REMOVE, ADD, CLOSER, STYLE)
 * @param travelStyle STYLE이면 바꿀 여행 스타일. 화면이 이 스타일로 다시 추천받는다 (course는 null)
 */
public record CourseEditResponse(int rank, Long replacedProductId, String message, CourseDto course, String reason,
                                 String action, String travelStyle) {

    public CourseEditResponse(int rank, Long replacedProductId, String message, CourseDto course, String reason) {
        this(rank, replacedProductId, message, course, reason, CourseEdit.Action.REPLACE.name(), null);
    }
}
