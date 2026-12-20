package com.tripit.config;

import java.io.IOException;
import java.security.Principal;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class NotificationWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log =
            LoggerFactory.getLogger(NotificationWebSocketHandler.class);

    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int SEND_BUFFER_SIZE_BYTES = 64 * 1024;

    private final ConcurrentMap<String, ConcurrentMap<String, WebSocketSession>>
            sessionsByLoginId = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        Principal principal = session.getPrincipal();
        if (principal == null) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }

        String loginId = principal.getName();
        WebSocketSession connection = new ConcurrentWebSocketSessionDecorator(
                session, SEND_TIME_LIMIT_MS, SEND_BUFFER_SIZE_BYTES
        );

        sessionsByLoginId.compute(loginId, (id, sessions) -> {
            ConcurrentMap<String, WebSocketSession> activeSessions =
                    sessions == null ? new ConcurrentHashMap<>() : sessions;
            activeSessions.put(session.getId(), connection);
            return activeSessions;
        });

        log.debug("알림 WebSocket 연결됨. 로그인 ID={}", loginId);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Principal principal = session.getPrincipal();
        if (principal == null) {
            return;
        }

        String loginId = principal.getName();
        sessionsByLoginId.computeIfPresent(loginId, (id, sessions) -> {
            sessions.remove(session.getId());
            return sessions.isEmpty() ? null : sessions;
        });

        log.debug("알림 WebSocket 연결 종료. 로그인 ID={}, 종료 코드={}",
                loginId, status.getCode());
    }

    public void sendChatMessageEvent(String recipientLoginId, long roomId) {
        sendChatEvent(recipientLoginId, roomId, "CHAT_MESSAGE");
    }

    public void sendChatReadEvent(String senderLoginId, long roomId) {
        sendChatEvent(senderLoginId, roomId, "CHAT_READ");
    }

    public void sendPurchaseNotification(String recipientLoginId, long requestId) {
        sendEvent(recipientLoginId, new TextMessage(
                "{\"type\":\"PURCHASE_NOTIFICATION\",\"requestId\":\"" + requestId + "\"}"
        ));
    }

    private void sendChatEvent(String recipientLoginId, long roomId, String eventType) {
        sendEvent(recipientLoginId, new TextMessage(
                "{\"type\":\"" + eventType + "\",\"roomId\":\"" + roomId + "\"}"
        ));
    }

    private void sendEvent(String recipientLoginId, TextMessage event) {
        ConcurrentMap<String, WebSocketSession> sessions = sessionsByLoginId.get(recipientLoginId);
        if (sessions == null) {
            return;
        }

        for (WebSocketSession session : sessions.values()) {
            if (!session.isOpen()) {
                continue;
            }

            try {
                session.sendMessage(event);
            } catch (IOException | IllegalStateException exception) {
                log.debug("소켓 알림 전송 실패. 연결 ID={}", session.getId(), exception);
            }
        }
    }
}