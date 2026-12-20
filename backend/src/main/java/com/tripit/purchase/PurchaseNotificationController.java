package com.tripit.purchase;

import java.security.Principal;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/me/purchase-notifications")
public class PurchaseNotificationController {

    private final PurchaseNotificationMapper mapper;

    @GetMapping
    public List<PurchaseNotificationResponse> getUnread(Principal principal) {
        return mapper.findUnread(principal.getName());
    }

    @PostMapping("/{notificationId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@PathVariable long notificationId, Principal principal) {
        mapper.markRead(notificationId, principal.getName());
    }
}
