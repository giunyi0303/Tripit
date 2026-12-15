package com.tripit.course.cache;

import com.tripit.condition.CourseConditions;
import com.tripit.course.dto.RecommendResponse;

/**
 * requestId 하나에 해당하는 추천 결과. 추천 이유 생성(reasons)과 코스 저장에서 다시 꺼내 쓴다.
 *
 * @param conditions 사용자가 요청한 조건 (완화 전). 추천 이유의 인원·예산·선호 근거
 */
public record RecommendSession(String requestId, CourseConditions conditions, RecommendResponse response) {
}
