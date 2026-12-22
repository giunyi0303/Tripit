package com.tripit.member;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Component
public class KakaoUnlinkClient {
    private final RestClient client;
    private final String url;
    public KakaoUnlinkClient(@Value("${tripit.auth.kakao.unlink-url:https://kapi.kakao.com/v1/user/unlink}") String url) {
        this.url = url;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().requestFactory(factory).build();
    }
    public void unlink(String token, String expectedId) {
        try {
            Map<?, ?> response = client.post().uri(url).headers(h -> h.setBearerAuth(token))
                    .retrieve().body(Map.class);
            if (response == null || !expectedId.equals(String.valueOf(response.get("id")))) throw new IllegalStateException();
        } catch (Exception exception) {
            // Never include provider responses or credentials in public errors.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "카카오 연결 해제에 실패했어요. 다시 본인 확인 후 시도해 주세요.");
        }
    }
}
