package com.tripit.purchase;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PurchaseNotificationMapper {

    List<PurchaseNotificationResponse> findUnread(@Param("loginId") String loginId);

    void markRead(@Param("id") long id, @Param("loginId") String loginId);

    void insert(
            @Param("memberId") long memberId,
            @Param("productId") long productId,
            @Param("type") String type,
            @Param("title") String title
    );

    String findActiveLoginId(@Param("memberId") long memberId);
}
