package com.tripit.purchase;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class PurchaseNotificationResponse {

    private String id;
    private String type;
    private String title;
    private String productTitle;
}
