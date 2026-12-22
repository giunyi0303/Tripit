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
    private String productThumbnailUrl;
    private String productType;
    private OffsetDateTime productSaleEndsAt;
    private long buyerId;
    private String buyerNickname;
    private int priceSnapshot;
    private String status;
    private String issueStatus;
    private String issueReason;
    private String issueDescription;
    private boolean sellerResponseSubmitted;
    private String issueDecisionReason;
    private OffsetDateTime createdAt;
    private OffsetDateTime transferDueAt;
    private OffsetDateTime paymentDueAt;

    public void setPaymentDueAtUtc(LocalDateTime paymentDueAtUtc) {
        paymentDueAt = paymentDueAtUtc == null ? null : paymentDueAtUtc.atOffset(ZoneOffset.UTC);
    }

    public void setTransferDueAtUtc(LocalDateTime transferDueAtUtc) {
        transferDueAt = transferDueAtUtc == null ? null : transferDueAtUtc.atOffset(ZoneOffset.UTC);
    }

    public void setProductSaleEndsAtUtc(LocalDateTime utc) {
        productSaleEndsAt = utc == null ? null : utc.atOffset(ZoneOffset.UTC);
    }

    public void setCreatedAtUtc(LocalDateTime createdAtUtc) {
        createdAt = createdAtUtc.atOffset(ZoneOffset.UTC);
    }
}
