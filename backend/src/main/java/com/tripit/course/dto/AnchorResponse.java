package com.tripit.course.dto;

import com.tripit.condition.ProductType;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 코스의 중심 매물. 화면은 이 값으로 지역과 날짜를 미리 채운다.
 *
 * @param startDate 이 매물로 만드는 여행의 기본 출발일 (매물을 쓰기 시작하는 날)
 * @param endDate 기본 도착일. 숙박은 체크아웃하는 날, 체험·이용권은 당일
 */
public record AnchorResponse(long productId, String title, ProductType type, String region, int price, int originPrice,
                             int people, LocalDateTime startAt, LocalDateTime endAt, LocalDate startDate, LocalDate endDate) {
}
