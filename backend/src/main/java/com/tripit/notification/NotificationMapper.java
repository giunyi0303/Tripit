package com.tripit.notification;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface NotificationMapper {

    List<NotificationItem> findRecent(@Param("memberId") long memberId, @Param("limit") int limit);

    int countUnread(@Param("memberId") long memberId);

    int markRead(@Param("id") long id, @Param("memberId") long memberId, @Param("now") LocalDateTime now);

    int markAllRead(@Param("memberId") long memberId, @Param("now") LocalDateTime now);

    /** 받은 알림 하나를 목록에서 지운다. 다른 회원의 알림이면 아무것도 바꾸지 않는다 */
    int hide(@Param("id") long id, @Param("memberId") long memberId, @Param("now") LocalDateTime now);

    int hideAll(@Param("memberId") long memberId, @Param("now") LocalDateTime now);
}
