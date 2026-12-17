package com.tripit.chat;

public final class ChatMessageStoredEvent {

    private final String recipientLoginId;
    private final long roomId;

    public ChatMessageStoredEvent(String recipientLoginId, long roomId) {
        this.recipientLoginId = recipientLoginId;
        this.roomId = roomId;
    }

    public String getRecipientLoginId() {
        return recipientLoginId;
    }

    public long getRoomId() {
        return roomId;
    }
}
