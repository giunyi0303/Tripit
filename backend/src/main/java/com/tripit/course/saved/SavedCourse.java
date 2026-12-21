package com.tripit.course.saved;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** courses 한 행. createdAt은 DB에 저장된 UTC다. people과 budget은 정하지 않고 추천받았으면 0이다. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SavedCourse {

    private Long id;
    private long memberId;
    private String title;
    private LocalDate startDate;
    private LocalDate endDate;
    private int people;
    private int budget;
    private int totalPrice;
    private BigDecimal score;
    private String reason;
    private boolean fallback;
    private LocalDateTime createdAt;

    /** 목록 조회에서만 채운다. 코스의 매물 수와, 그중 저장한 뒤 바뀌었거나 판매가 끝난 매물 수. */
    private int itemCount;
    private int changedItemCount;
    /** 목록 조회에서만 채운다. 판매가 끝난 매물 수, 매물 원가 합, 첫 매물의 지역 이름, 일정 순서로 처음 나오는 매물 사진. */
    private int endedItemCount;
    private int originalTotal;
    private String regionName;
    private String thumbnailUrl;
}
