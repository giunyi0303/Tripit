package com.tripit.chat;

import java.time.OffsetDateTime;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ChatMessageResponse {

    private Long id;                // 메시지 ID
    private String body;            // 메시지 본문
    private OffsetDateTime createdAt; // 보낸 시각
    private OffsetDateTime readAt;    // 상대방이 읽은 시각
    private boolean mine;           // 로그인한 회원이 보낸 메시지인지
}