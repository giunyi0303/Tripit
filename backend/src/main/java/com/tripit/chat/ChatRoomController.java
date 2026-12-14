package com.tripit.chat;

import java.security.Principal;

import lombok.RequiredArgsConstructor;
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
}