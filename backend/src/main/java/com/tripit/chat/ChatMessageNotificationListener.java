package com.tripit.chat;

import com.tripit.config.NotificationWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class ChatMessageNotificationListener {

    private final NotificationWebSocketHandler notificationWebSocketHandler;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void notifyRecipient(ChatMessageStoredEvent event) {
        notificationWebSocketHandler.sendChatMessageEvent(
                event.getRecipientLoginId(),
                event.getRoomId()
        );
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void notifySenderOfRead(ChatMessagesReadEvent event) {
        notificationWebSocketHandler.sendChatReadEvent(event.getSenderLoginId(), event.getRoomId());
    }
}
