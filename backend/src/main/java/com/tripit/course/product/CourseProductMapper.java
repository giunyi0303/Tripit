package com.tripit.course.product;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;

/** 코스 추천용 매물 조회. 매물 등록과 수정은 com.tripit.product.ProductMapper가 맡는다. */
@Mapper
public interface CourseProductMapper {

    /** 후보 필터. 할인율 순으로 limit개까지. 시각은 DB에 저장된 UTC 그대로다. */
    List<Product> findCandidates(CandidateQuery query);

    /** 지역 "어디든"일 때 후보 수, 평균 할인율 상위 지역. */
    List<RegionCandidateStat> findTopRegions(CandidateQuery query);
}
