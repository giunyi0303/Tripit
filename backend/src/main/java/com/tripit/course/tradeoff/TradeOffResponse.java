package com.tripit.course.tradeoff;

import java.util.List;

/**
 * @param currentCourses 지금 조건 그대로(완화 없이) 나오는 코스 수
 * @param suggestions 코스가 더 나오는 대안. 많이 나오는 순, 같으면 덜 바꾸는 순. 최대 3개
 * @param probes 확인해 본 대안 수 (탐색 횟수)
 */
public record TradeOffResponse(int currentCourses, List<TradeOff> suggestions, int probes) {
}
