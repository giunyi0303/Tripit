package com.tripit.external;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 외부 API 설정. 키가 비어 있으면 호출하지 않고 대체 동작을 쓴다 (이동시간은 직선거리 추정, 빈 일정 채우기는 생략).
 * 키는 환경변수로만 넣고 저장소에 올리지 않는다.
 */
@ConfigurationProperties("tripit.external")
public record ExternalApiProperties(KakaoMobility kakaoMobility, TourApi tourApi) {

    public ExternalApiProperties {
        kakaoMobility = kakaoMobility == null ? new KakaoMobility(null, null, null, 0, null) : kakaoMobility;
        tourApi = tourApi == null ? new TourApi(null, null, null, 0, null) : tourApi;
    }

    /**
     * @param coordinatePrecision 캐시 키 좌표 반올림 자릿수. 3이면 약 100m 단위
     */
    public record KakaoMobility(String baseUrl, String restApiKey, Duration timeout, int coordinatePrecision,
                                CacheSpec cache) {

        public KakaoMobility {
            baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://apis-navi.kakaomobility.com" : baseUrl;
            timeout = timeout == null ? Duration.ofSeconds(1) : timeout;
            coordinatePrecision = coordinatePrecision <= 0 ? 3 : coordinatePrecision;
            cache = cache == null ? new CacheSpec(Duration.ofHours(24), 50_000) : cache;
        }

        public boolean enabled() {
            return restApiKey != null && !restApiKey.isBlank();
        }
    }

    /**
     * @param serviceKey 공공데이터포털 일반 인증키. Encoding 키와 Decoding 키 모두 된다 (요청할 때 다시 URL 인코딩한다)
     */
    public record TourApi(String baseUrl, String serviceKey, Duration timeout, int numOfRows, CacheSpec cache) {

        public TourApi {
            // Decoding 키에는 %가 없으므로 %가 있으면 Encoding 키다. 그대로 쓰면 두 번 인코딩된다
            if (serviceKey != null && serviceKey.contains("%")) {
                serviceKey = URLDecoder.decode(serviceKey, StandardCharsets.UTF_8);
            }
            baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://apis.data.go.kr/B551011/KorService2" : baseUrl;
            timeout = timeout == null ? Duration.ofSeconds(1) : timeout;
            numOfRows = numOfRows <= 0 ? 20 : numOfRows;
            cache = cache == null ? new CacheSpec(Duration.ofHours(24), 10_000) : cache;
        }

        public boolean enabled() {
            return serviceKey != null && !serviceKey.isBlank();
        }
    }

    public record CacheSpec(Duration ttl, long maxSize) {
    }
}
