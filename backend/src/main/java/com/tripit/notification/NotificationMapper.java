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
}
