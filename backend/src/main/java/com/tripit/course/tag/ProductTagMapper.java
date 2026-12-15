package com.tripit.course.tag;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ProductTagMapper {

    /** 아직 태그하지 않았거나 다른 규칙 번호로 태그한 매물 (id, title). */
    List<ProductTagRow> findProductsToTag(@Param("ruleVersion") int ruleVersion, @Param("limit") int limit);

    void upsert(@Param("productId") long productId, @Param("tags") String tags, @Param("ruleVersion") int ruleVersion,
                @Param("taggedAt") LocalDateTime taggedAt);

    List<ProductTagRow> findTags(@Param("productIds") Collection<Long> productIds);
}
