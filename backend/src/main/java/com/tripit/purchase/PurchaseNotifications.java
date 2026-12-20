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
        PURCHASE_REJECTED("판매자가 구매 요청을 거절했어요.");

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
