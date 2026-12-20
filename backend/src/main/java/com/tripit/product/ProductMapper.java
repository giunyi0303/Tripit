package com.tripit.product;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ProductMapper {
    List<ProductSummaryResponse> findAvailable(@Param("region") String region,
                                               @Param("type") String type,
                                               @Param("keyword") String keyword,
                                               @Param("size") int size,
                                               @Param("offset") long offset);

    // 판매하는 상품의 정보를 보여주기
    long countAvailable(@Param("region") String region,
                        @Param("type") String type,
                        @Param("keyword") String keyword);

    int insertProduct(
            @Param("request") ProductCreateRequest request,
            @Param("usageStartUtc") LocalDateTime usageStartUtc,
            @Param("usageEndUtc") LocalDateTime usageEndUtc,
            @Param("saleEndsUtc") LocalDateTime saleEndsUtc,
            @Param("sellerId") long sellerId,
            @Param("generated") GeneratedProductId generated
    ); // 양도할 상품을 등록 하는 코드 sellerId 로 구분

    class GeneratedProductId {
        private Long id;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }
    }

    List<MyProductSummaryResponse> findBySellerId(@Param("sellerId") long sellerId);

    long countActiveBySellerId(@Param("sellerId") long sellerId);

    // 해당 판매자의 판매 가능 매물만 판매 중지한다.
    int stopActiveBySellerId(@Param("sellerId") long sellerId);

    // 판매 목록 상세보기 페이지
    MyProductDetailResponse findDetailByIdAndSellerId(
            @Param("productId") long productId,
            @Param("sellerId") long sellerId
    );
    // 판매중인 매물을 수정한다.
    int updateActiveProduct(
            @Param("productId") long productId,
            @Param("sellerId") long sellerId,
            @Param("data") ProductUpdateData data
    );
    // 구매자용 공개 상품 상세를 조회한다.
    ProductDetailResponse findPublicDetailById(@Param("productId") long productId, @Param("loginId") String loginId);
}
