package com.tripit.chat;

public final class ChatMessagesReadEvent {

    private final String senderLoginId;
    private final long roomId;

    public ChatMessagesReadEvent(String senderLoginId, long roomId) {
        this.senderLoginId = senderLoginId;
        this.roomId = roomId;
    }

    public String getSenderLoginId() {
        return senderLoginId;
    }

    public long getRoomId() {
        return roomId;
    }
}
