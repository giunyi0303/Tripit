package com.tripit.chat;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChatMessageMapper {

    // 로그인한 사람이 판매자인지 구매자인지 일단 먼저 확인
    boolean isParticipant(
            @Param("roomId") long roomId,
            @Param("memberId") long memberId
    );

    Long lockDeparture(@Param("roomId") long roomId, @Param("memberId") long memberId);

    void reopenRecipientRoom(@Param("roomId") long roomId, @Param("senderId") long senderId);

    // 지금까지 저장된 채팅을 올려준다
    int insertMessage(
            @Param("roomId") long roomId,
            @Param("senderId") long senderId,
            @Param("body") String body
    );

    // 최신 순으로 보여준다
    List<ChatMessageResponse> findRecentMessages(
            @Param("roomId") long roomId,
            @Param("memberId") long memberId
    );

    // 보낸 사람이 방에 있는 지 확인후 -> 회원 ID를 반환
    String findRecipientLoginId(
            @Param("roomId") long roomId,
            @Param("senderId") long senderId
    );

    int markIncomingMessagesRead(
            @Param("roomId") long roomId,
            @Param("memberId") long memberId,
            @Param("throughMessageId") long throughMessageId
    );
}