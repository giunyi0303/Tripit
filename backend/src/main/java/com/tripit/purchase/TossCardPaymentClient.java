package com.tripit.purchase;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;

import com.tripit.purchase.PurchasePaymentMapper.PaymentOrder;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Component
public class TossCardPaymentClient {

    private final String clientKey;
    private final String secretKey;
    private final RestClient client;

    public TossCardPaymentClient(
            @Value("${tripit.payment.toss.client-key:}") String clientKey,
            @Value("${tripit.payment.toss.secret-key:}") String secretKey
    ) {
        this.clientKey = clientKey;
        this.secretKey = secretKey;
        var requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()
        );
        requestFactory.setReadTimeout(Duration.ofSeconds(8));
        this.client = RestClient.builder()
                .baseUrl("https://api.tosspayments.com")
                .requestFactory(requestFactory)
                .build();
    }

    public String testClientKey() {
        if (!clientKey.startsWith("test_ck_") || !secretKey.startsWith("test_sk_")) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "토스 테스트 결제 키를 확인해 주세요.");
        }
        return clientKey;
    }

    public Approval confirm(Confirmation confirmation) {
        testClientKey();
        try {
            return client.post()
                    .uri("/v1/payments/confirm")
                    .headers(headers -> headers.setBasicAuth(secretKey, ""))
                    .header("Idempotency-Key", confirmation.orderId() + ":" + confirmation.paymentKey())
                    .body(confirmation)
                    .retrieve()
                    .body(Approval.class);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "결제 승인을 확인하지 못했습니다.");
        }
    }

    public Optional<Approval> findPaymentByOrderId(String orderId) {
        testClientKey();
        try {
            Approval payment = client.get()
                    .uri("/v1/payments/orders/{orderId}", orderId)
                    .headers(headers -> headers.setBasicAuth(secretKey, ""))
                    .retrieve()
                    .body(Approval.class);
            if (payment == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Missing payment lookup response.");
            }
            return Optional.of(payment);
        } catch (HttpClientErrorException.NotFound exception) {
            PaymentError error = exception.getResponseBodyAs(PaymentError.class);
            if (error != null && ("NOT_FOUND_PAYMENT".equals(error.code())
                    || "NOT_FOUND_PAYMENT_SESSION".equals(error.code()))) {
                return Optional.empty();
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Payment lookup failed.");
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Payment lookup failed.");
        }
    }

    private record PaymentError(String code) {}

    public Cancellation cancel(String paymentKey, String orderId) {
        return cancel(paymentKey, orderId, "전달 기한 초과");
    }

    public Cancellation cancelForReportedPurchase(String paymentKey, String orderId) {
        return cancel(paymentKey, orderId, "거래 문제 신고 승인");
    }

    private Cancellation cancel(String paymentKey, String orderId, String reason) {
        testClientKey();
        try {
            return client.post()
                    .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                    .headers(headers -> headers.setBasicAuth(secretKey, ""))
                    .header("Idempotency-Key", "tripit-cancel-" + orderId)
                    .body(new CancelRequest(reason))
                    .retrieve()
                    .body(Cancellation.class);
        } catch (RestClientException exception) {
            // 요청이 처리된 뒤 응답만 유실됐을 수 있어 결제 상태를 다시 조회한다.
            try {
                return client.get()
                        .uri("/v1/payments/{paymentKey}", paymentKey)
                        .headers(headers -> headers.setBasicAuth(secretKey, ""))
                        .retrieve()
                        .body(Cancellation.class);
            } catch (RestClientException lookupException) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "결제 취소를 확인하지 못했습니다.");
            }
        }
    }

    private record CancelRequest(String cancelReason) {}

    public record Cancellation(String paymentKey, String orderId, Integer totalAmount, Integer balanceAmount,
                               String currency, String status) {
        boolean confirmsFullCancellation(PaymentOrder order) {
            return "CANCELED".equals(status) && "KRW".equals(currency)
                    && order.getPaymentKey().equals(paymentKey) && order.getOrderId().equals(orderId)
                    && Integer.valueOf(order.getAmount()).equals(totalAmount) && Integer.valueOf(0).equals(balanceAmount);
        }
    }

    public record Confirmation(String paymentKey, String orderId, int amount) {}

    public record Approval(String paymentKey, String orderId, Integer totalAmount, String currency, String status) {}
}
