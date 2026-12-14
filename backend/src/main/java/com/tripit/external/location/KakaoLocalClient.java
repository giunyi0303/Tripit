package com.tripit.external.location;

import com.tripit.external.ExternalApiException;
import com.tripit.external.ExternalApiProperties;
import com.tripit.external.HttpClients;
import com.tripit.region.Region;
import com.tripit.region.RegionRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** 카카오 로컬 API의 키워드 장소 검색. 이동시간에 쓰는 카카오 REST API 키를 같이 쓴다. */
@Component
public class KakaoLocalClient {

    private static final String API = "카카오 로컬";
    private static final int MAX_RESULTS = 5;

    private final String key;
    private final RestClient restClient;
    private final RegionRegistry regions;

    @Autowired
    public KakaoLocalClient(ExternalApiProperties props, RegionRegistry regions) {
        this(props.kakaoMobility().restApiKey(), HttpClients.builder("https://dapi.kakao.com", Duration.ofSeconds(3)), regions);
    }

    KakaoLocalClient(String key, RestClient.Builder builder, RegionRegistry regions) {
        this.key = key;
        this.restClient = builder.build();
        this.regions = regions;
    }

    /** @throws ExternalApiException 키가 없거나 호출이 실패한 경우 */
    public List<Location> search(String query) {
        if (key == null || key.isBlank()) {
            throw new ExternalApiException(ExternalApiException.Kind.NETWORK_ERROR, API + " 키 없음");
        }
        JsonNode body;
        try {
            body = restClient.get()
                    .uri(b -> b.path("/v2/local/search/keyword.json").queryParam("query", "{query}")
                            .queryParam("size", MAX_RESULTS).build(Map.of("query", query)))
                    .header("Authorization", "KakaoAK " + key)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RuntimeException e) {
            throw HttpClients.translate(e, API);
        }
        List<Location> found = new ArrayList<>();
        for (JsonNode place : body == null ? List.<JsonNode>of() : body.path("documents")) {
            String address = place.path("address_name").asString("");
            Region region = regionOf(address);
            if (region != null) {
                found.add(new Location(place.path("place_name").asString(""), address, region.code(), region.name(),
                        place.path("y").asDouble(), place.path("x").asDouble()));
            }
        }
        return found;
    }

    /** 주소의 시·도로 정한다. 강릉은 강원과 따로 관리하므로 시·군·구까지 본다. */
    private Region regionOf(String address) {
        String[] parts = address.split(" ");
        if (parts.length > 1 && parts[0].startsWith("강원") && parts[1].startsWith("강릉")) {
            return regions.find("GANGNEUNG").orElse(null);
        }
        return regions.findMentions(parts[0]).stream().findFirst()
                .flatMap(mention -> regions.find(mention.code())).orElse(null);
    }
}
