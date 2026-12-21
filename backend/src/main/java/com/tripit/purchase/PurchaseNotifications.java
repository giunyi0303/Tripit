package com.tripit.purchase;

import com.tripit.config.NotificationWebSocketHandler;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class PurchaseNotifications {

    private final PurchaseNotificationMapper mapper;
    private final ApplicationEventPublisher publisher;
    private final NotificationWebSocketHandler socketHandler;

    @Transactional(propagation = Propagation.MANDATORY)
    public void store(long memberId, long productId, long requestId, Kind kind) {
        mapper.insert(memberId, productId, kind.name(), kind.title);
        String loginId = mapper.findActiveLoginId(memberId);
        if (loginId != null) {
            publisher.publishEvent(new Stored(loginId, requestId));
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendAfterCommit(Stored event) {
        socketHandler.sendPurchaseNotification(event.getLoginId(), event.getRequestId());
    }

    public enum Kind {
        PURCHASE_REQUESTED("새 구매 요청이 왔어요."),
        PURCHASE_ACCEPTED("판매자가 구매 요청을 수락했어요."),
        PURCHASE_REJECTED("판매자가 구매 요청을 거절했어요."),
        PURCHASE_WITHDRAWN("구매자가 구매 요청을 철회했어요."),
        PURCHASE_PAID("결제가 완료됐어요. 양도 정보를 등록해 주세요."),
        PURCHASE_TICKET_READY("전자티켓을 받을 수 있어요."),
        PURCHASE_TRANSFERRED("판매자가 양도 정보를 등록했어요."),
        PURCHASE_TRANSFER_DUE("전달 기한이 1시간 이내예요. 양도 정보를 등록해 주세요."),
        PURCHASE_CANCEL_REQUESTED("구매자가 전달 지연으로 취소를 요청했어요."),
        PURCHASE_COMPLETED("구매자가 인수를 확인해 거래가 완료됐어요."),
        PURCHASE_CANCELED("결제 전액 취소가 완료됐어요."),
        PURCHASE_SALE_CANCELED("결제 전액 취소가 완료됐어요."),
        PURCHASE_ISSUE_SUBMITTED("구매자가 거래 문제를 신고했어요."),
        PURCHASE_ISSUE_RESPONSE("판매자가 거래 문제 신고에 소명을 제출했어요."),
        PURCHASE_ISSUE_REJECTED("운영자가 거래 문제 신고를 기각했어요."),
        PURCHASE_SALE_ISSUE_REJECTED("운영자가 거래 문제 신고를 기각했어요."),
        PURCHASE_ISSUE_REFUNDED("거래 문제 신고에 따른 전액 환불이 완료됐어요."),
        PURCHASE_SALE_ISSUE_REFUNDED("거래 문제 신고에 따른 전액 환불이 완료됐어요.");

        private final String title;

        Kind(String title) {
            this.title = title;
        }
    }

    @Value
    static class Stored {
        String loginId;
        long requestId;
    }
}
