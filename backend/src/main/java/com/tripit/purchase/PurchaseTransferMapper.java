package com.tripit.purchase;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PurchaseTransferMapper {
    String findSellerRequestStatus(@Param("requestId") long requestId, @Param("sellerId") long sellerId);

    int markTransferred(@Param("requestId") long requestId, @Param("sellerId") long sellerId);

    void insertTransfer(@Param("requestId") long requestId, @Param("transferDetails") String transferDetails);

    String lockBuyerRequestStatus(@Param("requestId") long requestId, @Param("buyerId") long buyerId);

    int markCompleted(@Param("requestId") long requestId, @Param("buyerId") long buyerId);

    int markProductSold(@Param("productId") long productId);

    String findBuyerTransfer(@Param("requestId") long requestId, @Param("buyerId") long buyerId);
}
