package com.tripit.chat;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ChatMessageCreateRequest {

    private String body; // 메시지 본문
}