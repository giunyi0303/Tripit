package com.tripit.purchase;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PurchaseTransferMapper {
    TransferRecipient findTransferRecipient(@Param("requestId") long requestId, @Param("sellerId") long sellerId);

    CancellationTarget lockBuyerCancellationTarget(@Param("requestId") long requestId, @Param("buyerId") long buyerId);

    int markCanceled(@Param("requestId") long requestId, @Param("buyerId") long buyerId);

    int markCancellationRequested(@Param("requestId") long requestId, @Param("buyerId") long buyerId);

    int markTransferred(@Param("requestId") long requestId, @Param("sellerId") long sellerId);

    void insertTransfer(@Param("requestId") long requestId, @Param("transferDetails") String transferDetails);

    String lockBuyerRequestStatus(@Param("requestId") long requestId, @Param("buyerId") long buyerId);


    void insertIssueReport(@Param("requestId") long requestId, @Param("reason") String reason,
                           @Param("description") String description);

    int saveSellerIssueResponse(@Param("requestId") long requestId, @Param("description") String description);

    List<IssueReportForReview> findIssueReports(@Param("statuses") List<String> statuses,
                                               @Param("query") String query, @Param("requestNumber") String requestNumber,
                                               @Param("reason") String reason,
                                               @Param("offset") long offset, @Param("limit") int limit);

    IssueModeration findIssueModeration(@Param("requestId") long requestId);

    IssueParticipants findIssueParticipants(@Param("requestId") long requestId);

    RefundTarget lockIssueRefundTarget(@Param("requestId") long requestId);

    String lockIssueStatus(@Param("requestId") long requestId);

    int stopDisputedReservation(@Param("productId") long productId);

    int markIssueRefunded(@Param("requestId") long requestId);

    int markDisputedPurchaseCanceled(@Param("requestId") long requestId);

    int updateIssueStatus(@Param("requestId") long requestId, @Param("previousStatus") String previousStatus,
                          @Param("status") String status, @Param("decisionReason") String decisionReason);

    int markCompleted(@Param("requestId") long requestId, @Param("buyerId") long buyerId);

    int markProductSold(@Param("productId") long productId);

    void closePendingRequestsForSoldProduct(@Param("productId") long productId);

    String findBuyerTransfer(@Param("requestId") long requestId, @Param("buyerId") long buyerId);

    List<ReminderCandidate> findUpcomingTransfers();

    int markReminderSent(@Param("requestId") long requestId);

    record IssueReportForReview(String requestId, String productTitle, String reason, String description,
                                String status, LocalDateTime createdAt, String decisionReason, String sellerResponse) {}

    record IssueModeration(String status, String decisionReason) {}

    record IssueParticipants(long buyerId, long sellerId, long productId) {}

    record RefundTarget(long buyerId, long sellerId, String status) {}

    record ReminderCandidate(long requestId, long productId, long sellerId) {}

    record CancellationTarget(long productId, long sellerId, String status, boolean cancellationRequested) {}

    record TransferRecipient(long buyerId, long productId) {}
}
