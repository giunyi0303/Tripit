package com.tripit.purchase;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PurchaseIssueReviewMapper {
    TradeSummary findTradeSummary(@Param("requestId") long requestId);

    List<History> findHistory(@Param("requestId") long requestId);

    void insertHistory(@Param("requestId") long requestId, @Param("action") String action,
                       @Param("previousStatus") String previousStatus, @Param("status") String status,
                       @Param("reason") String reason, @Param("amount") Integer amount,
                       @Param("loginId") String loginId);

    record TradeSummary(String buyerId, String buyerNickname, String sellerId, String sellerNickname,
                        int requestAmount, Integer paidAmount, LocalDateTime paidAt,
                        LocalDateTime transferredAt, LocalDateTime completedAt) {}

    record History(String id, String action, String previousStatus, String status, String reason,
                   Integer amount, String actorLoginId, String actorNickname, LocalDateTime createdAt) {}
}
