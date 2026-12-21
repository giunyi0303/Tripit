package com.tripit.chat;

import java.util.List;

import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class ChatMessageService {

    private static final int MAX_MESSAGE_LENGTH = 1_000;

    private final MemberMapper memberMapper;
    private final ChatMessageMapper chatMessageMapper;
    private final ChatRoomMapper chatRoomMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public List<ChatMessageResponse> getMessages(long roomId, String loginId) {
        long memberId = requireParticipant(roomId, loginId);

        return chatMessageMapper.findRecentMessages(roomId, memberId);
    }

    @Transactional
    public void sendMessage(
            long roomId,
            String loginId,
            ChatMessageCreateRequest request
    ) {
        long senderId = requireActiveMember(loginId);
        if (chatRoomMapper.lockParticipantRoom(roomId, senderId) == null
                || chatMessageMapper.lockDeparture(roomId, senderId) != null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅방을 찾을 수 없습니다.");
        }
        String body = request.getBody();

        if (body == null || body.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "메시지를 입력해 주세요."
            );
        }

        String message = body.strip();
        if (message.codePointCount(0, message.length()) > MAX_MESSAGE_LENGTH) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "메시지는 1,000자까지 입력할 수 있습니다."
            );
        }

        chatMessageMapper.insertMessage(roomId, senderId, message);
        chatMessageMapper.reopenRecipientRoom(roomId, senderId);
        String recipientLoginId = chatMessageMapper.findRecipientLoginId(roomId, senderId);
        if (recipientLoginId != null) {
            eventPublisher.publishEvent(new ChatMessageStoredEvent(recipientLoginId, roomId));
        }
    }

    private long requireActiveMember(String loginId) {
        MemberLoginInfo member = memberMapper.findByLoginId(loginId);

        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "채팅을 사용할 수 있는 계정인지 확인해 주세요."
            );
        }

        return member.getId();
    }

    private long requireParticipant(long roomId, String loginId) {
        long memberId = requireActiveMember(loginId);
        if (!chatMessageMapper.isParticipant(roomId, memberId)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "채팅방을 찾을 수 없습니다."
            );
        }

        return memberId;
    }

    @Transactional
    public void markMessagesRead(long roomId, String loginId, long throughMessageId) {
        long memberId = requireParticipant(roomId, loginId);

        if (throughMessageId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "메시지 ID는 1 이상이어야 합니다."
            );
        }

        int updated = chatMessageMapper.markIncomingMessagesRead(roomId, memberId, throughMessageId);
        if (updated == 0) {
            return;
        }

        String senderLoginId = chatMessageMapper.findRecipientLoginId(roomId, memberId);
        if (senderLoginId != null) {
            eventPublisher.publishEvent(new ChatMessagesReadEvent(senderLoginId, roomId));
        }
    }
}