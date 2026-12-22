package com.tripit.purchase;

import java.util.List;
import java.util.Objects;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Positive;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/purchase-issues")
public class PurchaseIssueModerationController {

    private static final int PAGE_SIZE = 20;

    private final PurchaseTransferMapper transfers;
    private final PurchaseIssueAccess purchaseIssueAccess;
    private final PurchasePaymentService payments;
    private final PurchaseIssueEvidence issueEvidence;
    private final PurchaseNotifications notifications;
    private final TransactionTemplate transaction;
    private final PurchaseIssuePenaltyMapper penalties;
    private final PurchaseIssueReviewMapper reviews;

    public PurchaseIssueModerationController(PurchaseTransferMapper transfers, PurchaseIssueAccess purchaseIssueAccess,
                                             PurchasePaymentService payments, PurchaseIssueEvidence issueEvidence,
                                             PurchaseNotifications notifications, PlatformTransactionManager transactionManager,
                                             PurchaseIssuePenaltyMapper penalties, PurchaseIssueReviewMapper reviews) {
        this.transfers = transfers;
        this.penalties = penalties;
        this.reviews = reviews;
        this.purchaseIssueAccess = purchaseIssueAccess;
        this.payments = payments;
        this.issueEvidence = issueEvidence;
        this.notifications = notifications;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @GetMapping("/access")
    public OperatorAccess access(Authentication authentication) {
        return new OperatorAccess(purchaseIssueAccess.canManage(authentication));
    }

    @GetMapping
    public IssuePage list(@RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "ALL") IssueFilter filter,
                          @RequestParam(defaultValue = "") @Size(max = 100) String query,
                          @RequestParam(required = false) PurchaseTransferService.IssueReason reason) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String keyword = query.strip();
        String titlePattern = keyword.isEmpty() ? null
                : "%" + keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        var issues = transfers.findIssueReports(filter.statuses, titlePattern, keyword,
                reason == null ? null : reason.name(), (long) page * PAGE_SIZE, PAGE_SIZE + 1);
        boolean hasNext = issues.size() > PAGE_SIZE;
        return new IssuePage(hasNext ? issues.subList(0, PAGE_SIZE) : issues, hasNext);
    }

    @GetMapping("/{requestId}")
    public IssueDetail detail(@PathVariable long requestId) {
        var trade = reviews.findTradeSummary(requestId);
        if (trade == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return new IssueDetail(trade, reviews.findHistory(requestId));
    }

    public record IssueDetail(PurchaseIssueReviewMapper.TradeSummary trade,
                              List<PurchaseIssueReviewMapper.History> history) {}

    @GetMapping("/{requestId}/evidence")
    public List<PurchaseIssueEvidenceMapper.EvidenceItem> listEvidence(@PathVariable long requestId) {
        return issueEvidence.list(requestId);
    }

    @GetMapping("/{requestId}/evidence/{evidenceId}")
    public ResponseEntity<byte[]> evidenceImage(@PathVariable long requestId, @PathVariable long evidenceId) {
        return issueEvidence.image(requestId, evidenceId);
    }

    @PatchMapping("/{requestId}/status")
    public ResponseEntity<Void> updateStatus(@PathVariable long requestId, @Valid @RequestBody StatusUpdate update,
                                              Authentication authentication) {
        IssueStatus newStatus = update.status();
        String decisionReason = update.decisionReason() == null ? null : update.decisionReason().strip();
        if (newStatus.isDecision() && (decisionReason == null || decisionReason.isEmpty())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "처리 사유를 입력해 주세요.");
        }
        if (!newStatus.isDecision() && decisionReason != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (!update.previousStatus().canChangeTo(newStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        boolean approvingRefund = newStatus == IssueStatus.REFUND_APPROVED;
        transaction.executeWithoutResult(status -> storeStatus(requestId, update, decisionReason, approvingRefund, authentication.getName()));
        return approvingRefund ? retryRefund(requestId) : ResponseEntity.noContent().build();
    }

    private void storeStatus(long requestId, StatusUpdate update, String decisionReason, boolean approvingRefund, String loginId) {
        IssueStatus newStatus = update.status();
        var trade = reviews.findTradeSummary(requestId);
        if (trade == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (update.refundAmount() != null
                && (!approvingRefund || !update.refundAmount().equals(trade.paidAmount()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "결제 금액을 다시 확인해 주세요.");
        }
        if (transfers.updateIssueStatus(requestId, update.previousStatus().name(), newStatus.name(), decisionReason) == 0) {
            var current = transfers.findIssueModeration(requestId);
            if (current == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            boolean sameOutcome = newStatus.name().equals(current.status())
                    || (approvingRefund && IssueStatus.REFUNDED.name().equals(current.status()));
            if (!sameOutcome || !Objects.equals(decisionReason, current.decisionReason())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
            return;
        }
        reviews.insertHistory(requestId, newStatus.name(), update.previousStatus().name(), newStatus.name(),
                decisionReason, approvingRefund ? trade.paidAmount() : null, loginId);
        if (approvingRefund) penalties.record(requestId);
        if (newStatus == IssueStatus.REJECTED) {
            var target = transfers.findIssueParticipants(requestId);
            notifications.store(target.buyerId(), target.productId(), requestId,
                    PurchaseNotifications.Kind.PURCHASE_ISSUE_REJECTED);
            notifications.store(target.sellerId(), target.productId(), requestId,
                    PurchaseNotifications.Kind.PURCHASE_SALE_ISSUE_REJECTED);
        }
    }

    @GetMapping("/{requestId}/penalty")
    public PurchaseIssuePenaltyMapper.Penalty penalty(@PathVariable long requestId) {
        return penalties.find(requestId);
    }

    @PostMapping("/{requestId}/penalty-reversal")
    public ResponseEntity<Void> reversePenalty(@PathVariable long requestId, Authentication authentication,
                                               @Valid @RequestBody PenaltyReversal request) {
        String reason = request.reason().strip();
        transaction.executeWithoutResult(status -> {
            if (penalties.reverse(requestId, reason, authentication.getName()) == 0) {
                var current = penalties.find(requestId);
                if (current == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                if (!reason.equals(current.reversedReason())) throw new ResponseStatusException(HttpStatus.CONFLICT);
                return;
            }
            reviews.insertHistory(requestId, "PENALTY_REVERSED", null, null, reason, null, authentication.getName());
        });
        return ResponseEntity.noContent().build();
    }

    public record PenaltyReversal(@NotBlank @Size(max = 500) String reason) {}

    @PostMapping("/{requestId}/refund")
    public ResponseEntity<Void> retryRefund(@PathVariable long requestId) {
        return payments.refundReportedPurchase(requestId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.accepted().build();
    }

    public record OperatorAccess(boolean canManageIssues) {}

    public record IssuePage(List<PurchaseTransferMapper.IssueReportForReview> issues, boolean hasNext) {}

    public record StatusUpdate(@NotNull IssueStatus previousStatus, @NotNull IssueStatus status,
                               @Size(max = 500) String decisionReason, @Positive Integer refundAmount) {}

    public enum IssueFilter {
        ALL(List.of()),
        SUBMITTED(List.of("SUBMITTED")),
        IN_REVIEW(List.of("IN_REVIEW")),
        REFUND_APPROVED(List.of("REFUND_APPROVED")),
        COMPLETED(List.of("RESOLVED", "REFUNDED", "REJECTED"));

        private final List<String> statuses;

        IssueFilter(List<String> statuses) {
            this.statuses = statuses;
        }
    }

    public enum IssueStatus {
        SUBMITTED, IN_REVIEW, RESOLVED, REFUND_APPROVED, REFUNDED, REJECTED;

        boolean isDecision() {
            return this == REFUND_APPROVED || this == REJECTED;
        }

        boolean canChangeTo(IssueStatus next) {
            return switch (this) {
                case SUBMITTED, IN_REVIEW -> next == IN_REVIEW || next.isDecision();
                case RESOLVED -> next.isDecision();
                case REFUND_APPROVED, REFUNDED, REJECTED -> false;
            };
        }
    }
}
