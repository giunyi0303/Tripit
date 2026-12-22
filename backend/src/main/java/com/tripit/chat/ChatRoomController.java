package com.tripit.chat;

import java.security.Principal;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ChatRoomController {

    private final ChatRoomService chatRoomService;

    @PostMapping("/api/products/{productId}/chat-room")
    public ChatRoomResponse openRoom(
            @PathVariable("productId") long productId,
            Principal principal
    ) {
        return chatRoomService.openRoom(productId, principal.getName());
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/chat-room")
    public ChatRoomResponse openPurchaseRoom(@PathVariable long requestId, Principal principal) {
        return chatRoomService.openPurchaseRoom(requestId, principal.getName());
    }

    @PostMapping("/api/chat/rooms/{roomId}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leaveRoom(@PathVariable("roomId") long roomId, Principal principal) {
        chatRoomService.leaveRoom(roomId, principal.getName());
    }

    @GetMapping("/api/chat/rooms")
    public List<ChatRoomSummaryResponse> getMyRooms(Principal principal) {
        return chatRoomService.getMyRooms(principal.getName());
    }
}