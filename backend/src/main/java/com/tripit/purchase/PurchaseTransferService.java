package com.tripit.purchase;

import java.util.List;

import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PurchaseTransferService {

    private final MemberMapper members;
    private final PurchaseTransferMapper transfers;
    private final PurchaseRequestMapper requests;
    private final PurchaseNotifications notifications;
    private final PurchaseIssueEvidenceMapper evidence;

    @Transactional
    public void confirmReceipt(long requestId, String loginId) {
        long buyerId = requireActiveMember(loginId);
        Long productId = requests.findBuyerProductId(requestId, buyerId);
        if (productId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "구매 요청을 찾을 수 없습니다.");
        }

        // 결제와 수락 처리와 같은 순서로 상품 행을 먼저 잠근다.
        var product = requests.lockProduct(productId);
        String status = transfers.lockBuyerRequestStatus(requestId, buyerId);
        if ("COMPLETED".equals(status) && product != null && "SOLD".equals(product.getStatus())) {
            return;
        }
        if (!"TRANSFERRED".equals(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "양도가 끝난 거래만 인수 확인할 수 있습니다.");
        }
        String issueStatus = transfers.lockIssueStatus(requestId);
        if ("SUBMITTED".equals(issueStatus) || "IN_REVIEW".equals(issueStatus)
                || "REFUND_APPROVED".equals(issueStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "문제 신고가 처리 중이라 인수 확인할 수 없어요.");
        }
        if (transfers.markCompleted(requestId, buyerId) != 1 || transfers.markProductSold(productId) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "거래를 완료할 수 없는 상태입니다.");
        }
        transfers.closePendingRequestsForSoldProduct(productId);
        notifications.store(product.getSellerId(), productId, requestId, PurchaseNotifications.Kind.PURCHASE_COMPLETED);
    }

    @Transactional
    public void reportIssue(long requestId, String loginId, IssueReason reason, String description, List<PurchaseIssueEvidenceMapper.Image> images) {
        long buyerId = requireActiveMember(loginId);
        String status = transfers.lockBuyerRequestStatus(requestId, buyerId);
        if (status == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "구매 요청을 찾을 수 없습니다.");
        }
        if (!"TRANSFERRED".equals(status) && !"COMPLETED".equals(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "양도가 완료된 거래만 문제를 신고할 수 있어요.");
        }
        if (transfers.lockIssueStatus(requestId) == null) {
            transfers.insertIssueReport(requestId, reason.name(), description.strip());
            for (var image : images) {
                evidence.insert(requestId, image);
            }
            var target = transfers.findIssueParticipants(requestId);
            notifications.store(target.sellerId(), target.productId(), requestId,
                    PurchaseNotifications.Kind.PURCHASE_ISSUE_SUBMITTED);
        }
    }

    @Transactional
    public void respondToIssue(long requestId, String loginId, String description) {
        long sellerId = requireActiveMember(loginId);
        var recipient = transfers.findTransferRecipient(requestId, sellerId);
        if (recipient == null || transfers.lockIssueStatus(requestId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "신고를 찾을 수 없어요.");
        }
        if (transfers.saveSellerIssueResponse(requestId, description.strip()) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 소명을 제출했거나 신고 처리가 종료됐어요.");
        }
        for (long operatorId : members.findActiveAdminIds()) {
            notifications.store(operatorId, recipient.productId(), requestId,
                    PurchaseNotifications.Kind.PURCHASE_ISSUE_RESPONSE);
        }
    }

    public void requireIssueSeller(long requestId, String loginId) {
        long sellerId = requireActiveMember(loginId);
        if (transfers.findTransferRecipient(requestId, sellerId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    public enum IssueReason {
        INVALID_RESERVATION, ALREADY_USED, DIFFERENT_TERMS, OTHER
    }

    @Transactional
    public void requestCancellation(long requestId, String loginId) {
        long buyerId = requireActiveMember(loginId);
        var target = transfers.lockBuyerCancellationTarget(requestId, buyerId);
        if (target == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "구매 요청을 찾을 수 없습니다.");
        }
        if (target.cancellationRequested()) {
            return;
        }
        if (transfers.markCancellationRequested(requestId, buyerId) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "전달 기한이 지난 양도 대기 거래만 취소를 요청할 수 있습니다.");
        }
        notifications.store(target.sellerId(), target.productId(), requestId,
                PurchaseNotifications.Kind.PURCHASE_CANCEL_REQUESTED);
    }

    @Transactional
    public void register(long requestId, String loginId, String transferDetails) {
        long sellerId = requireActiveMember(loginId);
        var recipient = transfers.findTransferRecipient(requestId, sellerId);
        if (recipient == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "판매 요청을 찾을 수 없습니다.");
        }
        if (transfers.markTransferred(requestId, sellerId) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "현재 거래 상태에서는 양도 정보를 등록할 수 없습니다.");
        }
        transfers.insertTransfer(requestId, transferDetails.strip());
        notifications.store(recipient.buyerId(), recipient.productId(), requestId,
                PurchaseNotifications.Kind.PURCHASE_TRANSFERRED);
    }

    @Transactional(readOnly = true)
    public String getTransfer(long requestId, String loginId) {
        String details = transfers.findBuyerTransfer(requestId, requireActiveMember(loginId));
        if (details == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "양도 정보를 찾을 수 없습니다.");
        }
        return details;
    }

    private long requireActiveMember(String loginId) {
        MemberLoginInfo member = members.findByLoginId(loginId);
        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return member.getId();
    }
}
