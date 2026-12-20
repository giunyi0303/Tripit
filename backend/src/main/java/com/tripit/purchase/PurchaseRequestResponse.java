package com.tripit.purchase;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class PurchaseRequestResponse {

    private long id;
    private long productId;
    private int priceSnapshot;
    private String status;
}
