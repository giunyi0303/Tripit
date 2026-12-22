package com.tripit.purchase;

import java.util.List;

import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import com.tripit.purchase.PurchaseNotifications.Kind;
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
    private final PurchaseNotifications purchaseNotifications;

    @Transactional(readOnly = true)
    public List<SentPurchaseRequestResponse> getSentRequests(String loginId, boolean hidden) {
        return purchaseRequestMapper.findSentRequests(requireActiveMemberId(loginId), hidden);
    }

    @Transactional(readOnly = true)
    public List<ReceivedPurchaseRequestResponse> getReceivedRequests(String loginId, boolean hidden) {
        return purchaseRequestMapper.findReceivedRequests(requireActiveMemberId(loginId), hidden);
    }

    @Transactional
    public void hideRequest(long requestId, String loginId) {
        long memberId = requireActiveMemberId(loginId);
        if (purchaseRequestMapper.hideFinishedRequest(requestId, memberId) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "종료된 내 거래만 목록에서 숨길 수 있어요.");
        }
    }

    @Transactional
    public void restoreRequest(long requestId, String loginId) {
        purchaseRequestMapper.removeHiddenRequest(requestId, requireActiveMemberId(loginId));
    }

    private long requireActiveMemberId(String loginId) {
        MemberLoginInfo member = memberMapper.findByLoginId(loginId);
        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "구매 요청을 확인할 수 있는 계정인지 확인해 주세요."
            );
        }
        return member.getId();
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

        long buyerId = purchaseRequestMapper.findBuyerId(requestId);
        if (accept) {
            // Lock both members in ID order before a request can become an active purchase.
            Long first = memberMapper.lockActiveTradeMemberId(Math.min(buyerId, sellerId));
            if (first == null || memberMapper.lockActiveTradeMemberId(Math.max(buyerId, sellerId)) == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "거래 이용 제한 또는 탈퇴한 회원의 구매 요청은 수락할 수 없어요.");
            }
        }

        // Keep the product and request locks in the same order as the other purchase actions.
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

        purchaseNotifications.store(buyerId, productId, requestId,
                accept ? Kind.PURCHASE_ACCEPTED : Kind.PURCHASE_REJECTED);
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
        Long productSellerId = purchaseRequestMapper.findProductSellerId(productId);
        if (productSellerId == null) {
            if (purchaseRequestMapper.lockProduct(productId) == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "상품을 찾을 수 없습니다.");
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT, "구매 가능한 판매자를 찾을 수 없어요.");
        }
        if (memberMapper.lockActiveTradeMemberId(Math.min(buyerId, productSellerId)) == null
                || memberMapper.lockActiveTradeMemberId(Math.max(buyerId, productSellerId)) == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "거래 이용 제한 또는 탈퇴한 계정은 새 거래를 시작할 수 없어요.");
        }
        ProductForPurchase product = purchaseRequestMapper.lockProduct(productId);
        if (product == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "상품을 찾을 수 없습니다.");
        }

        PurchaseRequestResponse existing = purchaseRequestMapper.findLatestRequest(productId, buyerId);
        if (existing != null && !"WITHDRAWN".equals(existing.getStatus())
                && !"EXPIRED".equals(existing.getStatus())) {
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
        PurchaseRequestResponse created = purchaseRequestMapper.findLatestRequest(productId, buyerId);
        purchaseNotifications.store(sellerId, productId, created.getId(), Kind.PURCHASE_REQUESTED);
        return created;
    }
}
