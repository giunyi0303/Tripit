package com.tripit.purchase;

import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import com.tripit.purchase.PurchaseRequestMapper.ProductForPurchase;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PurchaseRequestService {

    private final MemberMapper memberMapper;
    private final PurchaseRequestMapper purchaseRequestMapper;

    @Transactional
    public PurchaseRequestResponse requestPurchase(long productId, String loginId) {
        MemberLoginInfo buyer = memberMapper.findByLoginId(loginId);
        if (buyer == null || !"ACTIVE".equals(buyer.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "구매 요청을 보낼 수 있는 계정인지 확인해 주세요."
            );
        }

        long buyerId = buyer.getId();
        ProductForPurchase product = purchaseRequestMapper.lockProduct(productId);
        if (product == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "상품을 찾을 수 없습니다.");
        }

        PurchaseRequestResponse existing = purchaseRequestMapper.findExistingRequest(productId, buyerId);
        if (existing != null) {
            return existing;
        }

        Long sellerId = product.getSellerId();
        if (sellerId != null && sellerId == buyerId) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "본인 상품에는 구매 요청을 보낼 수 없습니다.");
        }
        if (sellerId == null || !product.isAvailable()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "현재 구매 요청을 보낼 수 없는 상품입니다.");
        }

        purchaseRequestMapper.insertRequest(productId, buyerId, sellerId, product.getPrice());
        return purchaseRequestMapper.findExistingRequest(productId, buyerId);
    }
}
