package com.tripit.course.product;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 코스 추천용 매물 조회. 매물 등록과 수정은 com.tripit.product.ProductMapper가 맡는다. */
@Mapper
public interface CourseProductMapper {

    /** 후보 필터. 할인율 순으로 limit개까지. 시각은 DB에 저장된 UTC 그대로다. */
    List<Product> findCandidates(CandidateQuery query);

    /** 지역 "어디든"일 때 후보 수, 평균 할인율 상위 지역. */
    List<RegionCandidateStat> findTopRegions(CandidateQuery query);

    /** 회원이 판매 중인 매물 수. */
    int countOnSale(@Param("status") String status, @Param("now") LocalDateTime now);

    int countSellable(@Param("sellerId") long sellerId, @Param("status") String status, @Param("now") LocalDateTime now);

    /** 지금도 살 수 있는 매물의 id와 version만 조회한다. 캐시한 추천이 유효한지 확인할 때 쓴다. */
    List<Product> findSellable(@Param("ids") Collection<Long> ids, @Param("status") String status,
                               @Param("now") LocalDateTime now, @Param("excludedSellerId") Long excludedSellerId);

    List<Product> findSellableVersions(@Param("ids") Collection<Long> ids, @Param("status") String status,
                                       @Param("now") LocalDateTime now);
}
