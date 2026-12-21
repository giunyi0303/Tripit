package com.tripit.course.tradeoff;

import com.tripit.course.dto.RecommendRequest;

/**
 * 조건 하나를 바꾸면 나오는 코스.
 *
 * @param kind DATES, NIGHTS, REGION, BUDGET, PACE, AVOID
 * @param label 무엇을 바꾸는지. 예: "예산을 5만 원 늘리면 (35만 원)"
 * @param request 바꾼 조건 전체. 화면은 이 값으로 다시 추천받는다
 * @param courseCount 바꾼 조건으로 나오는 코스 수 (최대 3)
 * @param lowestPrice 그중 가장 싼 코스의 총액
 */
public record TradeOff(String kind, String label, RecommendRequest request, int courseCount, int lowestPrice) {
}
