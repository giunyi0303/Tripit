package com.tripit.chat;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class ChatRoomResponse {
    private final long roomId; // 채팅방 ID
    private final Long productId;

    public ChatRoomResponse(long roomId) {
        this(roomId, null);
    }
}