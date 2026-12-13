package com.tripit.listing;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ListingMapper {
    List<ListingSummaryResponse> findAvailable(@Param("region") String region,
                                               @Param("type") String type, @Param("size") int size, @Param("offset") long offset);

    // 판매하는 상품의 정보를 보여주기
    long countAvailable(@Param("region") String region, @Param("type") String type); // 검색 건수를 return 하는경우

    int insertListing(
            @Param("request") ListingCreateRequest request,
            @Param("usageStartUtc") LocalDateTime usageStartUtc,
            @Param("usageEndUtc") LocalDateTime usageEndUtc,
            @Param("saleEndsUtc") LocalDateTime saleEndsUtc,
            @Param("sellerId") long sellerId
    ); // 양도할 상품을 등록 하는 코드 sellerId 로 구분

    List<MyListingSummaryResponse> findBySellerId(@Param("sellerId") long sellerId);

    long countActiveBySellerId(@Param("sellerId") long sellerId);

    // 해당 판매자의 판매 가능 매물만 판매 중지한다.
    int stopActiveBySellerId(@Param("sellerId") long sellerId);

    // 판매 목록 상세보기 페이지
    MyListingDetailResponse findDetailByIdAndSellerId(
            @Param("listingId") long listingId,
            @Param("sellerId") long sellerId
    );
    // 판매중인 매물을 수정한다.
    int updateActiveListing(
            @Param("listingId") long listingId,
            @Param("sellerId") long sellerId,
            @Param("data") ListingUpdateData data
    );
}
