package com.tripit.course.engine;

import java.util.List;

/**
 * @param courses 점수 내림차순 상위 코스 (최대 top-k)
 * @param exploredNodes 탐색한 노드 수 (성능 측정용)
 * @param truncated 노드 상한에 걸려 탐색을 끊었는지
 * @param stats 탐색 과정 숫자 (버린 이유별 개수 등)
 */
public record EngineResult(List<CourseCandidate> courses, long exploredNodes, boolean truncated, EngineStats stats) {
}
