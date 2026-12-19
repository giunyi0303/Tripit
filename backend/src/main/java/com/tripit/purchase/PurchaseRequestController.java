package com.tripit.purchase;

import java.security.Principal;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PurchaseRequestController {

    private final PurchaseRequestService purchaseRequestService;

    @PostMapping("/api/products/{productId}/purchase-requests")
    public PurchaseRequestResponse requestPurchase(
            @PathVariable("productId") long productId,
            Principal principal
    ) {
        return purchaseRequestService.requestPurchase(productId, principal.getName());
    }
}
