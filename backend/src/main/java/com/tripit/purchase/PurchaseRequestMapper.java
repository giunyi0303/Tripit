package com.tripit.purchase;

import java.util.List;

import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PurchaseRequestMapper {

    void removeHiddenRequest(@Param("requestId") long requestId, @Param("memberId") long memberId);

    int hideFinishedRequest(@Param("requestId") long requestId, @Param("memberId") long memberId);

    List<SentPurchaseRequestResponse> findSentRequests(@Param("buyerId") long buyerId, @Param("hidden") boolean hidden);

    List<ReceivedPurchaseRequestResponse> findReceivedRequests(@Param("sellerId") long sellerId, @Param("hidden") boolean hidden);

    Long findRequestedProductId(@Param("requestId") long requestId, @Param("sellerId") long sellerId);

    long findBuyerId(@Param("requestId") long requestId);

    Long findProductIdForRequest(@Param("requestId") long requestId);

    String lockRequestStatus(@Param("requestId") long requestId, @Param("sellerId") long sellerId);

    int releaseReservation(@Param("productId") long productId);

    int reserveProduct(@Param("productId") long productId, @Param("sellerId") long sellerId);

    int decideRequest(@Param("requestId") long requestId, @Param("sellerId") long sellerId,
                      @Param("status") String status);

    Long findBuyerProductId(@Param("requestId") long requestId, @Param("buyerId") long buyerId);

    BuyerWithdrawal lockBuyerWithdrawal(@Param("requestId") long requestId, @Param("buyerId") long buyerId);
    int withdrawRequest(@Param("requestId") long requestId, @Param("buyerId") long buyerId);
    Boolean lockPayableBuyerRequest(@Param("requestId") long requestId, @Param("buyerId") long buyerId);

    List<ExpiredReservation> findExpiredReservations(@Param("afterRequestId") long afterRequestId,
                                                     @Param("batchSize") int batchSize);

    Boolean lockExpiredReservation(@Param("requestId") long requestId);

    int expireRequest(@Param("requestId") long requestId);

    PurchaseRequestResponse findBuyerRequest(@Param("requestId") long requestId, @Param("buyerId") long buyerId);

    int markPaid(@Param("requestId") long requestId, @Param("buyerId") long buyerId,
                 @Param("manualDelivery") boolean manualDelivery);

    Long findProductSellerId(@Param("productId") long productId);

    ProductForPurchase lockProduct(@Param("productId") long productId);

    PurchaseRequestResponse findLatestRequest(
            @Param("productId") long productId,
            @Param("buyerId") long buyerId
    );

    void insertRequest(
            @Param("productId") long productId,
            @Param("buyerId") long buyerId,
            @Param("sellerId") long sellerId,
            @Param("priceSnapshot") int priceSnapshot
    );

    record BuyerWithdrawal(long sellerId, String status, boolean withdrawn) {}

    record ExpiredReservation(long requestId, long productId, long buyerId) {}

    @Getter
    @Setter
    class ProductForPurchase {
        private long id;
        private Long sellerId;
        private int price;
        private String status;
        private boolean available;
    }
}
