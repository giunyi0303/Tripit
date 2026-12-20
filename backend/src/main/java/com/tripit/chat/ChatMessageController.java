package com.tripit.chat;

import java.security.Principal;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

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

    @PostMapping("/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markMessagesRead(
            @PathVariable("roomId") long roomId,
            @RequestParam("throughMessageId") long throughMessageId,
            Principal principal
    ) {
        chatMessageService.markMessagesRead(
                roomId,
                principal.getName(),
                throughMessageId
        );
    }
}