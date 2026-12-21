package com.tripit.purchase;

import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PurchasePaymentMapper {

    PaymentOrder lockApprovedOrder(@Param("requestId") long requestId);

    PaymentOrder lockOrder(@Param("requestId") long requestId);

    void insertOrder(@Param("requestId") long requestId, @Param("orderId") String orderId,
                     @Param("amount") int amount);

    void saveApproval(@Param("requestId") long requestId, @Param("paymentKey") String paymentKey);

    @Getter
    @Setter
    class PaymentOrder {
        private String orderId;
        private int amount;
        private String paymentKey;
    }
}
