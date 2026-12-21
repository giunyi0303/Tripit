package com.tripit.purchase;

import java.io.IOException;
import java.security.Principal;
import java.util.List;

import com.tripit.product.ElectronicTicketMapper;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class PurchaseRequestController {

    private final PurchaseRequestService purchaseRequestService;
    private final PurchasePaymentService paymentService;
    private final PurchaseTransferService transferService;
    private final ElectronicTicketMapper electronicTickets;
    private final PurchaseIssueEvidence issueEvidence;

    @GetMapping("/api/me/purchase-requests/{requestId}/ticket")
    public ResponseEntity<byte[]> downloadTicket(@PathVariable("requestId") long requestId, Principal principal) {
        var ticket = electronicTickets.findApprovedBuyerTicket(requestId, principal.getName());
        if (ticket == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "전자티켓을 찾을 수 없습니다.");
        }
        MediaType mediaType = MediaType.parseMediaType(ticket.mediaType());
        String extension = MediaType.IMAGE_JPEG.equals(mediaType) ? "jpg" : mediaType.getSubtype();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("ticket." + extension).build().toString())
                .body(ticket.contents());
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restoreRequest(@PathVariable("requestId") long requestId, Principal principal) {
        purchaseRequestService.restoreRequest(requestId, principal.getName());
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/hide")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hideRequest(@PathVariable("requestId") long requestId, Principal principal) {
        purchaseRequestService.hideRequest(requestId, principal.getName());
    }

    @GetMapping("/api/me/purchase-requests/sent")
    public List<SentPurchaseRequestResponse> getSentRequests(Principal principal,
            @RequestParam(defaultValue = "false") boolean hidden) {
        return purchaseRequestService.getSentRequests(principal.getName(), hidden);
    }

    @GetMapping("/api/me/purchase-requests/received")
    public List<ReceivedPurchaseRequestResponse> getReceivedRequests(Principal principal,
            @RequestParam(defaultValue = "false") boolean hidden) {
        return purchaseRequestService.getReceivedRequests(principal.getName(), hidden);
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void acceptRequest(@PathVariable("requestId") long requestId, Principal principal) {
        purchaseRequestService.decideRequest(requestId, principal.getName(), true);
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rejectRequest(@PathVariable("requestId") long requestId, Principal principal) {
        purchaseRequestService.decideRequest(requestId, principal.getName(), false);
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/withdraw")
    public ResponseEntity<Void> withdrawRequest(@PathVariable("requestId") long requestId, Principal principal) {
        if (!paymentService.withdraw(requestId, principal.getName())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/payment/prepare")
    public PurchasePaymentService.Checkout preparePayment(@PathVariable("requestId") long requestId,
                                                          Principal principal) {
        return paymentService.prepare(requestId, principal.getName());
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/payment")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void pay(@PathVariable("requestId") long requestId, Principal principal,
                    @Valid @RequestBody PaymentConfirmation request) {
        paymentService.confirm(requestId, principal.getName(),
                new TossCardPaymentClient.Confirmation(request.paymentKey(), request.orderId(), request.amount()));
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/payment/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelPayment(@PathVariable("requestId") long requestId, Principal principal) {
        paymentService.cancel(requestId, principal.getName());
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/transfer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void registerTransfer(@PathVariable("requestId") long requestId, Principal principal,
                                 @Valid @RequestBody TransferDetails request) {
        transferService.register(requestId, principal.getName(), request.transferDetails());
    }

    @GetMapping("/api/me/purchase-requests/{requestId}/transfer")
    public ResponseEntity<TransferDetails> getTransfer(@PathVariable("requestId") long requestId, Principal principal) {
        String details = transferService.getTransfer(requestId, principal.getName());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new TransferDetails(details));
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/confirm-receipt")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmReceipt(@PathVariable("requestId") long requestId, Principal principal) {
        transferService.confirmReceipt(requestId, principal.getName());
    }

    @PostMapping(value = "/api/me/purchase-requests/{requestId}/issue-report", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reportIssue(@PathVariable("requestId") long requestId, Principal principal,
                            @Valid @RequestBody IssueReport request) {
        transferService.reportIssue(requestId, principal.getName(), request.reason(), request.description(), List.of());
    }

    @PostMapping("/api/me/purchase-requests/{requestId}/issue-report/seller-response")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void submitSellerIssueResponse(@PathVariable("requestId") long requestId, Principal principal,
                                          @Valid @RequestBody SellerIssueResponse request) {
        transferService.respondToIssue(requestId, principal.getName(), request.description());
    }

    @PostMapping(value = "/api/me/purchase-requests/{requestId}/issue-report", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reportIssueWithEvidence(@PathVariable long requestId, Principal principal,
                                        @Valid @RequestPart("report") IssueReport request,
                                        @RequestPart(value = "images", required = false) List<MultipartFile> images)
            throws IOException {
        transferService.reportIssue(requestId, principal.getName(), request.reason(), request.description(),
                issueEvidence.readUploads(images));
    }

    @GetMapping("/api/me/purchase-requests/{requestId}/issue-report/evidence")
    public List<PurchaseIssueEvidenceMapper.EvidenceItem> listIssueEvidence(@PathVariable long requestId,
                                                                          Principal principal) {
        transferService.requireIssueSeller(requestId, principal.getName());
        return issueEvidence.list(requestId);
    }

    @GetMapping("/api/me/purchase-requests/{requestId}/issue-report/evidence/{evidenceId}")
    public ResponseEntity<byte[]> issueEvidenceImage(@PathVariable long requestId, @PathVariable long evidenceId,
                                                     Principal principal) {
        transferService.requireIssueSeller(requestId, principal.getName());
        return issueEvidence.image(requestId, evidenceId);
    }

    public record SellerIssueResponse(@NotBlank @Size(max = 1000) String description) {}

    public record IssueReport(@NotNull PurchaseTransferService.IssueReason reason,
                              @NotBlank @Size(max = 1000) String description) {}

    @PostMapping("/api/me/purchase-requests/{requestId}/cancel-request")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestCancellation(@PathVariable("requestId") long requestId, Principal principal) {
        transferService.requestCancellation(requestId, principal.getName());
    }

    public record TransferDetails(@NotBlank @Size(max = 1000) String transferDetails) {}

    public record PaymentConfirmation(
            @NotBlank @Size(max = 200) String paymentKey,
            @NotBlank @Size(max = 64) String orderId,
            @Positive int amount
    ) {}

    @PostMapping("/api/products/{productId}/purchase-requests")
    public PurchaseRequestResponse requestPurchase(
            @PathVariable("productId") long productId,
            Principal principal
    ) {
        return purchaseRequestService.requestPurchase(productId, principal.getName());
    }
}
