package com.tripit.external;

import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * 외부 API용 RestClient 공통 설정과 예외 변환.
 */
public final class HttpClients {

    private HttpClients() {
    }

    /** 연결·응답 타임아웃을 건 RestClient.Builder. 테스트에서는 MockRestServiceServer에 묶은 Builder를 대신 넣는다. */
    public static RestClient.Builder builder(String baseUrl, Duration timeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .proxy(ProxySelector.getDefault())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory);
    }

    public static ExternalApiException translate(RuntimeException e, String api) {
        if (e instanceof ExternalApiException external) {
            return external;
        }
        if (e instanceof RestClientResponseException response) {
            return new ExternalApiException(ExternalApiException.Kind.HTTP_ERROR,
                    api + " HTTP " + response.getStatusCode().value(), e);
        }
        if (e instanceof ResourceAccessException) {
            boolean timeout = hasCause(e, HttpTimeoutException.class);
            return new ExternalApiException(timeout ? ExternalApiException.Kind.TIMEOUT : ExternalApiException.Kind.NETWORK_ERROR,
                    api + " " + (timeout ? "타임아웃" : "연결 실패"), e);
        }
        return new ExternalApiException(ExternalApiException.Kind.BAD_RESPONSE, api + " 응답 처리 실패: " + e.getMessage(), e);
    }

    private static boolean hasCause(Throwable e, Class<? extends Throwable> type) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }
}
