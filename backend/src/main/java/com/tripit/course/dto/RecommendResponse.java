package com.tripit.course.dto;

import java.util.List;

/**
 * @param fallback 외부 호출(이동시간 검증, 빈 일정 채우기)이 실패해 대체 동작을 썼는지. 키가 없어서 안 부른 경우는 false
 * @param relaxed 후보가 없어 완화한 조건 순서 (DATE_PLUS_MINUS_1, NEARBY_REGION, BUDGET_PLUS_10). 없으면 null
 * @param nextAction 코스가 0개면 "WRITE_WANTED_POST" ('양도 구해요' 게시판 글쓰기 안내)
 */
public record RecommendResponse(
        String requestId,
        List<CourseDto> courses,
        boolean fallback,
        List<String> relaxed,
        String nextAction
) {
}
