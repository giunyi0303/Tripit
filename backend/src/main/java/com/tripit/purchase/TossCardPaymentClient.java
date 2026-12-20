package com.tripit.purchase;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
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

    public record Confirmation(String paymentKey, String orderId, int amount) {}

    public record Approval(String paymentKey, String orderId, Integer totalAmount, String currency, String status) {}
}
