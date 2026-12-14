package com.tripit.external.route;

import tools.jackson.databind.JsonNode;
import com.tripit.external.ExternalApiException;
import com.tripit.external.ExternalApiProperties;
import com.tripit.external.HttpClients;
import org.springframework.web.client.RestClient;

/**
 * 카카오모빌리티 길찾기 API (자동차 길찾기, GET /v1/directions).
 * <pre>
 * Authorization: KakaoAK {REST API 키}
 * origin, destination = "경도,위도"
 * 응답 routes[0].result_code 0이면 성공, summary.duration(초)
 * </pre>
 * 탐색 중에는 부르지 않고, 최종 후보 코스의 이동 구간에만 부른다 (노션 4장).
 */
public class KakaoMobilityClient implements RouteClient {

    private static final String API = "카카오모빌리티";
    /** 출발지와 도착지가 5m 이내라 경로를 만들지 않음. 이동시간 0으로 본다. */
    private static final int RESULT_TOO_CLOSE = 104;

    private final boolean enabled;
    private final RestClient restClient;

    public KakaoMobilityClient(ExternalApiProperties.KakaoMobility props, RestClient.Builder builder) {
        this.enabled = props.enabled();
        this.restClient = builder
                .defaultHeader("Authorization", "KakaoAK " + (props.restApiKey() == null ? "" : props.restApiKey()))
                .build();
    }

    public static KakaoMobilityClient create(ExternalApiProperties.KakaoMobility props) {
        return new KakaoMobilityClient(props, HttpClients.builder(props.baseUrl(), props.timeout()));
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public int drivingMinutes(double fromLat, double fromLng, double toLat, double toLng) {
        JsonNode body;
        try {
            body = restClient.get()
                    .uri(b -> b.path("/v1/directions")
                            .queryParam("origin", fromLng + "," + fromLat)
                            .queryParam("destination", toLng + "," + toLat)
                            .queryParam("priority", "RECOMMEND")
                            .queryParam("summary", "true")
                            .build())
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RuntimeException e) {
            throw HttpClients.translate(e, API);
        }
        JsonNode route = body == null ? null : body.path("routes").path(0);
        if (route == null || route.isMissingNode()) {
            throw new ExternalApiException(ExternalApiException.Kind.BAD_RESPONSE, API + " routes가 비어 있음");
        }
        int resultCode = route.path("result_code").asInt(-1);
        if (resultCode == RESULT_TOO_CLOSE) {
            return 0;
        }
        if (resultCode != 0) {
            throw new ExternalApiException(ExternalApiException.Kind.NO_ROUTE,
                    API + " 경로 없음 result_code=" + resultCode + " " + route.path("result_msg").asString(""));
        }
        JsonNode duration = route.path("summary").path("duration");
        if (!duration.isNumber()) {
            throw new ExternalApiException(ExternalApiException.Kind.BAD_RESPONSE, API + " summary.duration 없음");
        }
        return (int) Math.ceil(duration.asDouble() / 60.0);
    }
}
