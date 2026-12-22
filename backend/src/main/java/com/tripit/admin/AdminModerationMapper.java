package com.tripit.admin;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AdminModerationMapper {
    PendingCounts pendingCounts();
    List<ProductRow> findProducts(@Param("query") String query, @Param("filter") String filter,
                                  @Param("offset") long offset, @Param("limit") int limit);
    ProductRow findProduct(@Param("id") long id);
    ProductState lockProduct(@Param("id") long id);
    int stopProduct(@Param("id") long id, @Param("version") int version);
    List<MemberRow> findMembers(@Param("query") String query, @Param("filter") String filter,
                                @Param("offset") long offset, @Param("limit") int limit);
    MemberRow findMember(@Param("id") long id);
    MemberState lockMember(@Param("id") long id);
    int restrictMember(@Param("id") long id, @Param("restricted") boolean restricted, @Param("version") int version);
    List<TradeRow> findTrades(@Param("id") long id, @Param("offset") long offset, @Param("limit") int limit);
    List<ReportRow> findReports(@Param("productId") Long productId, @Param("memberId") Long memberId,
                               @Param("offset") long offset, @Param("limit") int limit);
    List<Event> findEvents(@Param("productId") Long productId, @Param("memberId") Long memberId);
    void insertEvent(@Param("productId") Long productId, @Param("memberId") Long memberId,
                     @Param("action") String action, @Param("reason") String reason, @Param("loginId") String loginId);

    record PendingCounts(long submitted, long inReview, long refundPending) {}
    record ProductState(boolean adminStopped, int version) {}
    record MemberState(String loginId, String role, String status, boolean tradingRestricted, int restrictionVersion) {}
    record ProductRow(String id, String title, String status, boolean adminStopped, int version,
                      String sellerId, String sellerNickname, int reportCount, int pendingReports) {}
    record MemberRow(String id, String loginId, String nickname, String status, String role,
                     boolean tradingRestricted, int restrictionVersion, int tradeCount,
                     int reportCount, int confirmedIssueCount) {}
    record TradeRow(String requestId, String productTitle, String buyerId, String sellerId, int amount,
                    String status, LocalDateTime createdAt) {}
    record ReportRow(String requestId, String productTitle, String buyerId, String sellerId,
                     String reason, String description, String status, String decisionReason, LocalDateTime createdAt) {}
    record Event(String id, String action, String reason, String actorLoginId, LocalDateTime createdAt) {}
}
