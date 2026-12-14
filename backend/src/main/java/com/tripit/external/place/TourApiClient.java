package com.tripit.external.place;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.tripit.external.ExternalApiException;
import com.tripit.external.ExternalApiProperties;
import com.tripit.external.HttpClients;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.web.client.RestClient;

/**
 * 한국관광공사 TourAPI 위치기반 관광정보 조회 (locationBasedList2).
 * <pre>
 * GET {baseUrl}/locationBasedList2?serviceKey=&MobileOS=ETC&MobileApp=tripit&_type=json
 *     &mapX={경도}&mapY={위도}&radius={m}&contentTypeId={12 관광지 | 39 음식점}&arrange=E(거리순)
 * </pre>
 * 결과가 없으면 items가 빈 문자열("")로 오고, 결과가 1건이면 item이 배열이 아닌 객체로 올 수 있어 둘 다 처리한다.
 * 인증키 오류 같은 일부 오류는 _type=json이어도 XML로 오므로 JSON이 아니면 실패로 본다.
 */
public class TourApiClient implements PlaceClient {

    private static final String API = "TourAPI";
    private static final String OPERATION = "/locationBasedList2";

    private final ExternalApiProperties.TourApi props;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public TourApiClient(ExternalApiProperties.TourApi props, RestClient.Builder builder, ObjectMapper objectMapper) {
        this.props = props;
        this.restClient = builder.build();
        this.objectMapper = objectMapper;
    }

    public static TourApiClient create(ExternalApiProperties.TourApi props, ObjectMapper objectMapper) {
        return new TourApiClient(props, HttpClients.builder(props.baseUrl(), props.timeout()), objectMapper);
    }

    @Override
    public boolean enabled() {
        return props.enabled();
    }

    @Override
    public List<Place> nearby(double lat, double lng, int radiusMeters, PlaceType type) {
        String raw;
        try {
            raw = restClient.get()
                    .uri(b -> b.path(OPERATION)
                            .queryParam("serviceKey", "{key}")
                            .queryParam("MobileOS", "ETC")
                            .queryParam("MobileApp", "tripit")
                            .queryParam("_type", "json")
                            .queryParam("mapX", lng)
                            .queryParam("mapY", lat)
                            .queryParam("radius", radiusMeters)
                            .queryParam("contentTypeId", type.contentTypeId())
                            .queryParam("arrange", "E")
                            .queryParam("numOfRows", props.numOfRows())
                            .queryParam("pageNo", 1)
                            .build(Map.of("key", props.serviceKey() == null ? "" : props.serviceKey())))
                    .retrieve()
                    .body(String.class);
        } catch (RuntimeException e) {
            throw HttpClients.translate(e, API);
        }
        return parse(raw, type);
    }

    List<Place> parse(String raw, PlaceType type) {
        JsonNode root;
        try {
            root = objectMapper.readTree(raw == null ? "" : raw);
        } catch (JacksonException e) {
            throw new ExternalApiException(ExternalApiException.Kind.BAD_RESPONSE, API + " JSON이 아닌 응답: " + abbreviate(raw), e);
        }
        if (root == null || root.isMissingNode() || !root.has("response")) {
            throw new ExternalApiException(ExternalApiException.Kind.BAD_RESPONSE, API + " response 없음: " + abbreviate(raw));
        }
        JsonNode header = root.path("response").path("header");
        String resultCode = header.path("resultCode").asString("");
        if (!"0000".equals(resultCode) && !"00".equals(resultCode)) {
            throw new ExternalApiException(ExternalApiException.Kind.BAD_RESPONSE,
                    API + " resultCode=" + resultCode + " " + header.path("resultMsg").asString(""));
        }
        JsonNode items = root.path("response").path("body").path("items");
        JsonNode item = items.isObject() ? items.path("item") : null;
        List<Place> places = new ArrayList<>();
        if (item == null || item.isMissingNode() || item.isNull()) {
            return places; // 결과 없음 (items가 "")
        }
        if (item.isArray()) {
            item.forEach(node -> places.add(toPlace(node, type)));
        } else {
            places.add(toPlace(item, type));
        }
        places.removeIf(p -> p == null);
        return places;
    }

    private static Place toPlace(JsonNode node, PlaceType type) {
        double lng = node.path("mapx").asDouble(Double.NaN);
        double lat = node.path("mapy").asDouble(Double.NaN);
        if (Double.isNaN(lat) || Double.isNaN(lng)) {
            return null;
        }
        return new Place(
                node.path("contentid").asString(""),
                type,
                node.path("title").asString(""),
                lat,
                lng,
                blankToNull(node.path("addr1").asString(null)),
                blankToNull(node.path("firstimage").asString(null)));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 200 ? s.substring(0, 200) + "..." : s;
    }
}
