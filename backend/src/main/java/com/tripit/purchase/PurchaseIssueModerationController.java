package com.tripit.purchase;

import java.util.List;
import java.util.Objects;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/purchase-issues")
public class PurchaseIssueModerationController {

    private static final int PAGE_SIZE = 20;

    private final PurchaseTransferMapper transfers;
    private final PurchaseIssueAccess purchaseIssueAccess;

    public PurchaseIssueModerationController(PurchaseTransferMapper transfers, PurchaseIssueAccess purchaseIssueAccess) {
        this.transfers = transfers;
        this.purchaseIssueAccess = purchaseIssueAccess;
    }

    @GetMapping("/access")
    public OperatorAccess access(Authentication authentication) {
        return new OperatorAccess(purchaseIssueAccess.canManage(authentication));
    }

    @GetMapping
    public IssuePage list(@RequestParam(defaultValue = "0") int page) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var issues = transfers.findIssueReports((long) page * PAGE_SIZE, PAGE_SIZE + 1);
        boolean hasNext = issues.size() > PAGE_SIZE;
        return new IssuePage(hasNext ? issues.subList(0, PAGE_SIZE) : issues, hasNext);
    }

    @PatchMapping("/{requestId}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateStatus(@PathVariable long requestId, @Valid @RequestBody StatusUpdate update) {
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
        if (transfers.updateIssueStatus(requestId, update.previousStatus().name(), newStatus.name(), decisionReason) > 0) {
            return;
        }
        var current = transfers.findIssueModeration(requestId);
        if (current == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (!newStatus.name().equals(current.status()) || !Objects.equals(decisionReason, current.decisionReason())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    public record OperatorAccess(boolean canManageIssues) {}

    public record IssuePage(List<PurchaseTransferMapper.IssueReportForReview> issues, boolean hasNext) {}

    public record StatusUpdate(@NotNull IssueStatus previousStatus, @NotNull IssueStatus status,
                               @Size(max = 500) String decisionReason) {}

    public enum IssueStatus {
        SUBMITTED, IN_REVIEW, RESOLVED, REFUND_APPROVED, REJECTED;

        boolean isDecision() {
            return this == REFUND_APPROVED || this == REJECTED;
        }

        boolean canChangeTo(IssueStatus next) {
            return switch (this) {
                case SUBMITTED, IN_REVIEW -> next == IN_REVIEW || next.isDecision();
                case RESOLVED -> next.isDecision();
                case REFUND_APPROVED, REJECTED -> false;
            };
        }
    }
}
