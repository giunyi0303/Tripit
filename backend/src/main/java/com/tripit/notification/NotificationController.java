package com.tripit.notification;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 헤더 종 아이콘의 알림. notifications 테이블을 쓰며 지금은 코스 알림만 들어온다. */
@RestController
public class NotificationController {

    static final int RECENT_LIMIT = 20;

    private final NotificationMapper mapper;
    private final MemberMapper memberMapper;
    private final Clock clock;

    public NotificationController(NotificationMapper mapper, MemberMapper memberMapper, Clock clock) {
        this.mapper = mapper;
        this.memberMapper = memberMapper;
        this.clock = clock;
    }

    /** @param link 눌렀을 때 갈 화면. 코스 알림은 그 조건으로 다시 추천받는 화면이다 */
    public record Item(long id, String type, String title, String body, Long productId, String link,
                       @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime createdAt, boolean read) {
    }

    public record Inbox(int unreadCount, List<Item> items) {
    }

    @GetMapping("/api/notifications")
    public Inbox inbox(Principal principal) {
        long memberId = memberId(principal);
        List<Item> items = mapper.findRecent(memberId, RECENT_LIMIT).stream().map(this::item).toList();
        return new Inbox(mapper.countUnread(memberId), items);
    }

    @PostMapping("/api/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@PathVariable("id") long id, Principal principal) {
        mapper.markRead(id, memberId(principal), LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));
    }

    @PostMapping("/api/notifications/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void readAll(Principal principal) {
        mapper.markAllRead(memberId(principal), LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));
    }

    /** 받은 알림 지우기. 없거나 다른 회원의 알림이어도 같은 응답을 준다 (알림이 있는지 알려주지 않으려고) */
    @DeleteMapping("/api/notifications/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hide(@PathVariable("id") long id, Principal principal) {
        mapper.hide(id, memberId(principal), LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));
    }

    @DeleteMapping("/api/notifications")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hideAll(Principal principal) {
        mapper.hideAll(memberId(principal), LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));
    }

    private Item item(NotificationItem n) {
        String link = n.getAlertId() != null ? "#/courses?alert=" + n.getAlertId()
                : n.getProductId() != null ? "#/products/" + n.getProductId() : null;
        LocalDateTime created = n.getCreatedAt().atOffset(ZoneOffset.UTC).atZoneSameInstant(clock.getZone()).toLocalDateTime();
        return new Item(n.getId(), n.getType(), n.getTitle(), n.getBody(), n.getProductId(), link, created, n.getReadAt() != null);
    }

    private long memberId(Principal principal) {
        MemberLoginInfo member = memberMapper.findByLoginId(principal.getName());
        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "활성 회원 정보를 찾을 수 없습니다.");
        }
        return member.getId();
    }
}
