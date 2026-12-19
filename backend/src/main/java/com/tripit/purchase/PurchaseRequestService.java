package com.tripit.purchase;

import java.util.List;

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

    @Transactional(readOnly = true)
    public List<ReceivedPurchaseRequestResponse> getReceivedRequests(String loginId) {
        MemberLoginInfo seller = memberMapper.findByLoginId(loginId);
        if (seller == null || !"ACTIVE".equals(seller.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "구매 요청을 확인할 수 있는 계정인지 확인해 주세요."
            );
        }

        return purchaseRequestMapper.findReceivedRequests(seller.getId());
    }

    @Transactional
    public void decideRequest(long requestId, String loginId, boolean accept) {
        MemberLoginInfo seller = memberMapper.findByLoginId(loginId);
        if (seller == null || !"ACTIVE".equals(seller.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "구매 요청을 처리할 수 있는 계정인지 확인해 주세요.");
        }

        long sellerId = seller.getId();
        Long productId = purchaseRequestMapper.findRequestedProductId(requestId, sellerId);
        if (productId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "구매 요청을 찾을 수 없습니다.");
        }

        // Keep the lock order consistent with request creation: product first, request second.
        ProductForPurchase product = purchaseRequestMapper.lockProduct(productId);
        if (product == null || product.getSellerId() == null || product.getSellerId() != sellerId) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "구매 요청을 찾을 수 없습니다.");
        }

        String currentStatus = purchaseRequestMapper.lockRequestStatus(requestId, sellerId);
        String nextStatus = accept ? "ACCEPTED" : "REJECTED";
        if (nextStatus.equals(currentStatus)) {
            return;
        }
        if (!"REQUESTED".equals(currentStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 처리된 구매 요청입니다.");
        }
        if (accept && purchaseRequestMapper.reserveProduct(productId, sellerId) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "판매 중이고 마감 전인 상품만 예약할 수 있습니다.");
        }
        if (purchaseRequestMapper.decideRequest(requestId, sellerId, nextStatus) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "구매 요청을 처리할 수 없습니다.");
        }
    }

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
