package com.tripit.chat;

import java.security.Principal;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat/rooms/{roomId}/messages")
public class ChatMessageController {

    private final ChatMessageService chatMessageService;

    @GetMapping
    public List<ChatMessageResponse> getMessages(
            @PathVariable("roomId") long roomId,
            Principal principal
    ) {
        return chatMessageService.getMessages(roomId, principal.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public void sendMessage(
            @PathVariable("roomId") long roomId,
            @RequestBody ChatMessageCreateRequest request,
            Principal principal
    ) {
        chatMessageService.sendMessage(roomId, principal.getName(), request);
    }
}