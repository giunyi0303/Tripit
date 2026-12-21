package com.tripit.course.saved;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 저장한 코스 목록의 한 줄.
 *
 * @param changedItemCount 저장한 뒤 수정됐거나 판매가 끝난 매물 수
 * @param endedItemCount 판매가 끝난 매물 수
 * @param originalTotal 매물 원가 합 (원가가 없는 매물은 저장할 때 가격)
 * @param regionName 지역 이름. 모르면 null
 * @param thumbnailUrl 일정 순서로 처음 나오는 매물 사진. 없으면 null
 * @param savedAt 저장한 시각 (한국 시간)
 */
public record SavedCourseSummary(
        long id,
        String title,
        LocalDate startDate,
        LocalDate endDate,
        int people,
        int totalPrice,
        int itemCount,
        int changedItemCount,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime savedAt,
        int endedItemCount,
        int originalTotal,
        String regionName,
        String thumbnailUrl
) {
}
