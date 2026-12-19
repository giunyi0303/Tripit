package com.tripit.purchase;

import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PurchaseRequestMapper {

    ProductForPurchase lockProduct(@Param("productId") long productId);

    PurchaseRequestResponse findExistingRequest(
            @Param("productId") long productId,
            @Param("buyerId") long buyerId
    );

    void insertRequest(
            @Param("productId") long productId,
            @Param("buyerId") long buyerId,
            @Param("sellerId") long sellerId,
            @Param("priceSnapshot") int priceSnapshot
    );

    @Getter
    @Setter
    class ProductForPurchase {
        private Long sellerId;
        private int price;
        private boolean available;
    }
}
