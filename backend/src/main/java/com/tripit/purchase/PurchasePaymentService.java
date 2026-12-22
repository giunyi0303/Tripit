package com.tripit.purchase;

import java.util.UUID;

import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import com.tripit.product.ElectronicTicketMapper;
import com.tripit.purchase.PurchasePaymentMapper.PaymentOrder;
import com.tripit.purchase.PurchaseRequestMapper.ExpiredReservation;
import com.tripit.purchase.PurchaseRequestMapper.ProductForPurchase;
import com.tripit.purchase.TossCardPaymentClient.Approval;
import com.tripit.purchase.TossCardPaymentClient.Cancellation;
import com.tripit.purchase.TossCardPaymentClient.Confirmation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PurchasePaymentService {

    private final MemberMapper members;
    private final PurchaseRequestMapper requests;
    private final PurchasePaymentMapper payments;
    private final TossCardPaymentClient toss;
    private final ElectronicTicketMapper electronicTickets;
    private final PurchaseTransferMapper transfers;
    private final PurchaseNotifications notifications;
    private final PurchaseIssueReviewMapper issueReviews;

    @Transactional
    public Checkout prepare(long requestId, String loginId) {
        String clientKey = toss.testClientKey();
        long buyerId = requireActiveBuyer(loginId);
        ProductForPurchase product = lockProduct(requestId, buyerId);
        requirePayable(requestId, buyerId, product);

        PaymentOrder order = payments.lockOrder(requestId);
        if (order != null) {
            return new Checkout(clientKey, order.getOrderId(), order.getAmount());
        }
        PurchaseRequestResponse request = requests.findBuyerRequest(requestId, buyerId);
        String orderId = UUID.randomUUID().toString();
        payments.insertOrder(requestId, orderId, request.getPriceSnapshot());
        return new Checkout(clientKey, orderId, request.getPriceSnapshot());
    }

    @Transactional
    public void confirm(long requestId, String loginId, Confirmation confirmation) {
        long buyerId = requireActiveBuyer(loginId);
        ProductForPurchase product = lockProduct(requestId, buyerId);
        PaymentOrder order = payments.lockOrder(requestId);
        if (order == null || !order.getOrderId().equals(confirmation.orderId())
                || order.getAmount() != confirmation.amount()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "주문번호 또는 결제 금액이 일치하지 않습니다.");
        }
        if (order.getPaymentKey() != null) {
            if (order.getPaymentKey().equals(confirmation.paymentKey())) return;
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 승인된 주문입니다.");
        }

        requirePayable(requestId, buyerId, product);
        Approval approval = toss.confirm(confirmation);
        if (!matchesOrder(order, approval) || !"DONE".equals(approval.status())
                || !confirmation.paymentKey().equals(approval.paymentKey())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "결제사 승인 결과가 주문과 일치하지 않습니다.");
        }

        storeApproval(requestId, buyerId, product, approval);
    }

    @Transactional
    public void expireReservation(ExpiredReservation reservation) {
        long requestId = reservation.requestId();
        ProductForPurchase product = requests.lockProduct(reservation.productId());
        if (product == null || !"RESERVED".equals(product.getStatus())
                || !Boolean.TRUE.equals(requests.lockExpiredReservation(requestId))) {
            return;
        }

        if (!canReleaseUnpaidReservation(requestId, reservation.buyerId(), product)) {
            return;
        }

        if (requests.expireRequest(requestId) != 1 || requests.releaseReservation(product.getId()) != 1) {
            throw new IllegalStateException("Could not expire unpaid reservation " + requestId);
        }
    }

    @Transactional
    public boolean withdraw(long requestId, String loginId) {
        long buyerId = requireActiveBuyer(loginId);
        ProductForPurchase product = lockProduct(requestId, buyerId);
        var target = requests.lockBuyerWithdrawal(requestId, buyerId);
        if (product == null || target == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (target.withdrawn()) return true;

        boolean accepted = "ACCEPTED".equals(target.status());
        if (!accepted && !"REQUESTED".equals(target.status())) {
            return false;
        }
        if (accepted && (!"RESERVED".equals(product.getStatus())
                || !canReleaseUnpaidReservation(requestId, buyerId, product))) {
            return false;
        }

        if (requests.withdrawRequest(requestId, buyerId) != 1
                || (accepted && requests.releaseReservation(product.getId()) != 1)) {
            throw new IllegalStateException("Could not withdraw purchase request " + requestId);
        }
        notifications.store(target.sellerId(), product.getId(), requestId,
                PurchaseNotifications.Kind.PURCHASE_WITHDRAWN);
        return true;
    }

    private boolean canReleaseUnpaidReservation(long requestId, long buyerId, ProductForPurchase product) {
        PaymentOrder order = payments.lockOrder(requestId);
        if (order == null) return true;
        if (order.getPaymentKey() != null) return false;

        // A successful approval may have reached Toss before the local transaction failed.
        Approval payment = toss.findPaymentByOrderId(order.getOrderId()).orElse(null);
        if (payment == null) return true;
        if (!matchesOrder(order, payment)) return false;
        if ("DONE".equals(payment.status())) {
            storeApproval(requestId, buyerId, product, payment);
            return false;
        }
        return switch (payment.status()) {
            case "ABORTED", "EXPIRED", "CANCELED" -> true;
            default -> false;
        };
    }

    private boolean matchesOrder(PaymentOrder order, Approval payment) {
        return payment != null && payment.paymentKey() != null && !payment.paymentKey().isBlank()
                && payment.status() != null && "KRW".equals(payment.currency())
                && order.getOrderId().equals(payment.orderId())
                && Integer.valueOf(order.getAmount()).equals(payment.totalAmount());
    }

    private void storeApproval(long requestId, long buyerId, ProductForPurchase product, Approval approval) {
        boolean electronicDelivery = electronicTickets.existsForProduct(product.getId());

        if (requests.markPaid(requestId, buyerId, !electronicDelivery) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "결제 결과를 저장할 수 없습니다.");
        }
        payments.saveApproval(requestId, approval.paymentKey());
        if (electronicDelivery) {
            if (transfers.markTransferred(requestId, product.getSellerId()) != 1) {
                throw new IllegalStateException("전자티켓 양도 상태를 저장할 수 없습니다.");
            }
            notifications.store(buyerId, product.getId(), requestId, PurchaseNotifications.Kind.PURCHASE_TICKET_READY);
        } else {
            notifications.store(product.getSellerId(), product.getId(), requestId, PurchaseNotifications.Kind.PURCHASE_PAID);
        }
    }

    @Transactional
    public void cancel(long requestId, String loginId) {
        long buyerId = requireActiveBuyer(loginId);
        // 승인과 인수 확인과 같은 순서로 상품 행을 먼저 잠근다.
        lockProduct(requestId, buyerId);
        var target = transfers.lockBuyerCancellationTarget(requestId, buyerId);
        if (target == null || !target.cancellationRequested()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "취소 접수된 거래만 결제를 취소할 수 있습니다.");
        }
        if ("CANCELED".equals(target.status())) {
            return;
        }
        if (!"PAID".equals(target.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "현재 거래 상태에서는 결제를 취소할 수 없습니다.");
        }
        PaymentOrder order = payments.lockApprovedOrder(requestId);
        if (order == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "승인된 결제를 찾을 수 없습니다.");
        }

        var result = toss.cancel(order.getPaymentKey(), order.getOrderId());
        if (result == null || !result.confirmsFullCancellation(order)) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "결제사의 전액 취소를 확인하지 못했습니다.");
        }
        if (transfers.markCanceled(requestId, buyerId) != 1) {
            throw new IllegalStateException("결제 취소 결과를 저장할 수 없습니다.");
        }
        requests.releaseReservation(target.productId());
        notifications.store(buyerId, target.productId(), requestId, PurchaseNotifications.Kind.PURCHASE_CANCELED);
        notifications.store(target.sellerId(), target.productId(), requestId,
                PurchaseNotifications.Kind.PURCHASE_SALE_CANCELED);
    }

    @Transactional
    public boolean refundReportedPurchase(long requestId) {
        Long productId = requests.findProductIdForRequest(requestId);
        // Keep the product and purchase lock order used by the other payment operations.
        if (productId == null || requests.lockProduct(productId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        var target = transfers.lockIssueRefundTarget(requestId);
        String issueStatus = transfers.lockIssueStatus(requestId);
        if (target == null || issueStatus == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if ("REFUNDED".equals(issueStatus) && "CANCELED".equals(target.status())) {
            return true;
        }
        boolean awaitingReceipt = "TRANSFERRED".equals(target.status());
        if (!"REFUND_APPROVED".equals(issueStatus) || (!awaitingReceipt && !"COMPLETED".equals(target.status()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        PaymentOrder order = payments.lockApprovedOrder(requestId);
        if (order == null) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "승인된 토스 결제 정보를 찾을 수 없어요.");
        }

        Cancellation result;
        try {
            result = toss.cancelForReportedPurchase(order.getPaymentKey(), order.getOrderId());
        } catch (ResponseStatusException exception) {
            return false;
        }
        if (result == null || !result.confirmsFullCancellation(order)) {
            return false;
        }

        if (transfers.markIssueRefunded(requestId) != 1 || transfers.markDisputedPurchaseCanceled(requestId) != 1) {
            throw new IllegalStateException("Could not store the confirmed issue refund " + requestId);
        }
        issueReviews.insertHistory(requestId, "REFUNDED", "REFUND_APPROVED", "REFUNDED",
                "토스 전액 취소 확인", order.getAmount(), null);
        if (awaitingReceipt) {
            transfers.stopDisputedReservation(productId);
        }
        notifications.store(target.buyerId(), productId, requestId, PurchaseNotifications.Kind.PURCHASE_ISSUE_REFUNDED);
        notifications.store(target.sellerId(), productId, requestId, PurchaseNotifications.Kind.PURCHASE_SALE_ISSUE_REFUNDED);
        return true;
    }

    private long requireActiveBuyer(String loginId) {
        MemberLoginInfo member = members.findByLoginId(loginId);
        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return member.getId();
    }

    private ProductForPurchase lockProduct(long requestId, long buyerId) {
        Long productId = requests.findBuyerProductId(requestId, buyerId);
        if (productId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "구매 요청을 찾을 수 없습니다.");
        }
        return requests.lockProduct(productId);
    }

    private void requirePayable(long requestId, long buyerId, ProductForPurchase product) {
        if (product == null || !"RESERVED".equals(product.getStatus())
                || !Boolean.TRUE.equals(requests.lockPayableBuyerRequest(requestId, buyerId))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "현재 결제를 진행할 수 없습니다.");
        }
    }

    public record Checkout(String clientKey, String orderId, int amount) {}
}
