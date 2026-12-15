package com.tripit.course.saved;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 저장할 추천 코스. 가격과 일정은 요청으로 받지 않고 서버가 보관한 추천 결과에서 읽는다.
 *
 * @param requestId 추천 응답의 requestId
 * @param rank 그 응답에서 몇 번째 코스인지
 */
public record SaveCourseRequest(@NotBlank String requestId, @NotNull @Min(1) Integer rank) {
}
