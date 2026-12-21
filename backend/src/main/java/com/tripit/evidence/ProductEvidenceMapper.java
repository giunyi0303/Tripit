package com.tripit.evidence;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ProductEvidenceMapper {

    ProductForEvidence lockProduct(@Param("productId") long productId);

    String findReviewStatus(@Param("productId") long productId);

    void insertSubmission(
            @Param("productId") long productId,
            @Param("request") ProductEvidenceRequest request
    );

    void replaceSubmission(
            @Param("productId") long productId,
            @Param("request") ProductEvidenceRequest request
    );

    @Getter
    @Setter
    class ProductForEvidence {
        private Long sellerId;
        private LocalDateTime usageStartAt;
        private int capacity;
    }
}
