package com.tripit.external;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.tripit.external.route.KakaoMobilityClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class KakaoMobilityClientTest {

    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://apis-navi.kakaomobility.com");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final KakaoMobilityClient client = new KakaoMobilityClient(
            new ExternalApiProperties.KakaoMobility(null, "test-key", null, 0, null), builder);

    @Test
    void 경로_소요시간을_분으로_올림해서_돌려준다() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://apis-navi.kakaomobility.com/v1/directions")))
                .andExpect(header("Authorization", "KakaoAK test-key"))
                .andExpect(queryParam("origin", "128.88,37.75"))
                .andExpect(queryParam("destination", "128.9,37.8"))
                .andRespond(withSuccess("""
                        {"routes": [{"result_code": 0, "result_msg": "길찾기 성공",
                                     "summary": {"distance": 7300, "duration": 721}}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.drivingMinutes(37.75, 128.88, 37.8, 128.9)).isEqualTo(13);
        server.verify();
    }

    @Test
    void 출발지와_도착지가_너무_가까우면_0분() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://apis-navi.kakaomobility.com/v1/directions")))
                .andRespond(withSuccess("""
                        {"routes": [{"result_code": 104, "result_msg": "출발지와 도착지가 5 m 이내로 설정된 경우 경로를 탐색할 수 없음"}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.drivingMinutes(37.75, 128.88, 37.75, 128.88)).isZero();
    }

    @Test
    void 경로가_없으면_NO_ROUTE() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://apis-navi.kakaomobility.com/v1/directions")))
                .andRespond(withSuccess("{\"routes\": [{\"result_code\": 1, \"result_msg\": \"길찾기 결과를 찾을 수 없음\"}]}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.drivingMinutes(33.5, 126.5, 37.75, 128.88))
                .isInstanceOfSatisfying(ExternalApiException.class, e -> assertThat(e.kind()).isEqualTo(ExternalApiException.Kind.NO_ROUTE));
    }

    @Test
    void HTTP_오류는_HTTP_ERROR() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://apis-navi.kakaomobility.com/v1/directions")))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.drivingMinutes(37.75, 128.88, 37.8, 128.9))
                .isInstanceOfSatisfying(ExternalApiException.class, e -> assertThat(e.kind()).isEqualTo(ExternalApiException.Kind.HTTP_ERROR));
    }

    @Test
    void 키가_없으면_사용하지_않는다() {
        KakaoMobilityClient noKey = new KakaoMobilityClient(
                new ExternalApiProperties.KakaoMobility(null, "", null, 0, null), RestClient.builder());

        assertThat(noKey.enabled()).isFalse();
        assertThat(client.enabled()).isTrue();
    }
}
