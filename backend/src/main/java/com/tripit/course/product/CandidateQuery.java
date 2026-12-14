package com.tripit.course.product;

import com.tripit.condition.ProductType;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class CandidateQuery {

    private final String status;
    /** null이면 지역 조건 없이 조회 (지역별 통계용) */
    private final String regionCode;
    /** DB와 같은 UTC 기준 조회 범위와 현재 시각 */
    private final LocalDateTime from;
    private final LocalDateTime to;
    private final LocalDateTime now;
    private final int people;
    private final int maxPrice;
    private final List<ProductType> types;
    private final int limit;
    /** 이 회원이 올린 매물은 뺀다. null이면 빼지 않는다 */
    private final Long excludedSellerId;
}
