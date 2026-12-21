package com.tripit.notification;

import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/** 알림 한 건. createdAt, readAt은 UTC로 읽는다. alertId는 코스 알림일 때만 있다. */
@Getter
@Setter
public class NotificationItem {
    private long id;
    private String type;
    private String title;
    private String body;
    private Long productId;
    private Long alertId;
    private LocalDateTime createdAt;
    private LocalDateTime readAt;
}
