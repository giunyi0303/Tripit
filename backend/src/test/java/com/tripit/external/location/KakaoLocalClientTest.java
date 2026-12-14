package com.tripit.external.location;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.tripit.external.ExternalApiException;
import com.tripit.support.TestFixtures;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class KakaoLocalClientTest {

    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://dapi.kakao.com");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final KakaoLocalClient client = new KakaoLocalClient("test-key", builder, TestFixtures.REGIONS);

    @Test
    void 주소의_시도로_지역을_정하고_강릉은_강원과_나눈다() {
        server.expect(requestTo(Matchers.startsWith("https://dapi.kakao.com/v2/local/search/keyword.json?query=")))
                .andExpect(header("Authorization", "KakaoAK test-key"))
                .andRespond(withSuccess("""
                        {"documents": [
                          {"place_name": "호텔", "address_name": "강원특별자치도 강릉시 강문동 1", "x": "128.92", "y": "37.79"},
                          {"place_name": "속초 호텔", "address_name": "강원특별자치도 속초시 조양동 1", "x": "128.6", "y": "38.19"},
                          {"place_name": "리조트", "address_name": "경기 광주시 곤지암읍 1", "x": "127.3", "y": "37.3"},
                          {"place_name": "해외", "address_name": "", "x": "0", "y": "0"}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.search("호텔 & 리조트")).extracting(Location::region).containsExactly("GANGNEUNG", "GANGWON", "GYEONGGI");
    }

    @Test
    void 키가_없거나_호출이_실패하면_ExternalApiException이다() {
        server.expect(requestTo(Matchers.anything())).andRespond(withServerError());

        assertThatThrownBy(() -> client.search("호텔")).isInstanceOf(ExternalApiException.class);
        assertThatThrownBy(() -> new KakaoLocalClient("", RestClient.builder(), TestFixtures.REGIONS).search("호텔"))
                .isInstanceOf(ExternalApiException.class);
    }
}
