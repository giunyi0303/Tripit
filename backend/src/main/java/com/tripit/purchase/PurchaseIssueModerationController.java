package com.tripit.purchase;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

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
        String newStatus = update.status().name();
        if (transfers.updateIssueStatus(requestId, update.previousStatus().name(), newStatus) > 0) {
            return;
        }
        String currentStatus = transfers.findIssueStatus(requestId);
        if (currentStatus == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (!newStatus.equals(currentStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    public record OperatorAccess(boolean canManageIssues) {}

    public record IssuePage(List<PurchaseTransferMapper.IssueReportForReview> issues, boolean hasNext) {}

    public record StatusUpdate(@NotNull IssueStatus previousStatus, @NotNull IssueStatus status) {}

    public enum IssueStatus {
        SUBMITTED, IN_REVIEW, RESOLVED
    }
}
