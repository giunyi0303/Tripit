package com.tripit.purchase;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ReceivedPurchaseRequestResponse {

    private long id;
    private long productId;
    private String productTitle;
    private String productStatus;
    private String buyerNickname;
    private int priceSnapshot;
    private String status;
    private OffsetDateTime createdAt;

    public void setCreatedAtUtc(LocalDateTime createdAtUtc) {
        createdAt = createdAtUtc.atOffset(ZoneOffset.UTC);
    }
}
