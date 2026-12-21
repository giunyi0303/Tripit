package com.tripit.course.saved;

import com.tripit.course.dto.CourseDto;
import java.util.List;

/**
 * 저장 코스에서 판매가 끝난 매물을 바꾼 대체 코스.
 *
 * @param soldTitles 판매가 끝난 매물
 * @param previousPrice 저장할 때의 코스 금액
 * @param requestId 대체 코스를 적용할 때 보낸다
 * @param courses 대체 코스. 앞일수록 판 매물과 같은 유형을 새로 넣은 코스다. 비어 있으면 대체할 매물이 없다
 */
public record RepairResponse(long courseId, List<String> soldTitles, int previousPrice, String requestId,
                             List<CourseDto> courses) {
}
