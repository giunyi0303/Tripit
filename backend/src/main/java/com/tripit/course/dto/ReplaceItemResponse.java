package com.tripit.course.dto;

/** @param reason 바뀐 코스의 추천 이유. LLM을 다시 부르지 않고 템플릿으로 만든다 */
public record ReplaceItemResponse(CourseDto course, String reason) {
}
