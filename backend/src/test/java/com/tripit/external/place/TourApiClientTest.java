package com.tripit.external.place;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.tripit.external.ExternalApiException;
import com.tripit.external.ExternalApiProperties;
import com.tripit.support.TestFixtures;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class TourApiClientTest {

    private static final String BASE = "https://apis.data.go.kr/B551011/KorService2";

    private final RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final TourApiClient client = new TourApiClient(
            new ExternalApiProperties.TourApi(BASE, "a+b/c==", null, 10, null), builder, TestFixtures.OBJECT_MAPPER);

    @Test
    void 위치기반_목록을_장소로_바꾼다() {
        server.expect(requestTo(Matchers.startsWith(BASE + "/locationBasedList2")))
                .andExpect(queryParam("serviceKey", "a%2Bb%2Fc%3D%3D")) // 인증키 특수문자는 인코딩해서 보낸다
                .andExpect(queryParam("contentTypeId", "39"))
                .andExpect(queryParam("radius", "5000"))
                .andExpect(queryParam("arrange", "E"))
                .andRespond(withSuccess("""
                        {"response": {"header": {"resultCode": "0000", "resultMsg": "OK"},
                          "body": {"items": {"item": [
                            {"contentid": "100", "contenttypeid": "39", "title": "초당 순두부", "mapx": "128.91", "mapy": "37.79",
                             "addr1": "강원특별자치도 강릉시", "firstimage": ""},
                            {"contentid": "101", "contenttypeid": "39", "title": "바다 카페", "mapx": "128.92", "mapy": "37.80"}
                          ]}, "numOfRows": 10, "pageNo": 1, "totalCount": 2}}}
                        """, MediaType.APPLICATION_JSON));

        List<Place> places = client.nearby(37.79, 128.91, 5000, PlaceType.RESTAURANT);

        assertThat(places).extracting(Place::contentId).containsExactly("100", "101");
        assertThat(places.get(0).lat()).isEqualTo(37.79);
        assertThat(places.get(0).lng()).isEqualTo(128.91);
        assertThat(places.get(0).address()).isEqualTo("강원특별자치도 강릉시");
        assertThat(places.get(0).imageUrl()).isNull();
        assertThat(places.get(0).type()).isEqualTo(PlaceType.RESTAURANT);
    }

    @Test
    void Encoding_키를_넣어도_두_번_인코딩하지_않는다() {
        assertThat(new ExternalApiProperties.TourApi(BASE, "a%2Bb%2Fc%3D%3D", null, 10, null).serviceKey())
                .isEqualTo("a+b/c==");
    }

    @Test
    void 결과가_1건이면_item이_객체로_온다() {
        List<Place> places = client.parse("""
                {"response": {"header": {"resultCode": "0000"}, "body": {"items": {"item":
                  {"contentid": "7", "title": "경포대", "mapx": "128.9", "mapy": "37.8"}}}}}
                """, PlaceType.ATTRACTION);

        assertThat(places).extracting(Place::title).containsExactly("경포대");
    }

    @Test
    void 결과가_없으면_items가_빈_문자열로_온다() {
        List<Place> places = client.parse("""
                {"response": {"header": {"resultCode": "0000"}, "body": {"items": "", "totalCount": 0}}}
                """, PlaceType.ATTRACTION);

        assertThat(places).isEmpty();
    }

    @Test
    void 인증키_오류처럼_XML로_오면_실패() {
        assertThatThrownBy(() -> client.parse(
                "<OpenAPI_ServiceResponse><cmmMsgHeader><returnAuthMsg>SERVICE_KEY_IS_NOT_REGISTERED_ERROR</returnAuthMsg>"
                        + "</cmmMsgHeader></OpenAPI_ServiceResponse>", PlaceType.ATTRACTION))
                .isInstanceOfSatisfying(ExternalApiException.class,
                        e -> assertThat(e.kind()).isEqualTo(ExternalApiException.Kind.BAD_RESPONSE));
    }

    @Test
    void 결과_코드가_실패면_실패() {
        assertThatThrownBy(() -> client.parse("""
                {"response": {"header": {"resultCode": "22", "resultMsg": "LIMITED_NUMBER_OF_SERVICE_REQUESTS_EXCEEDS_ERROR"}}}
                """, PlaceType.ATTRACTION))
                .isInstanceOf(ExternalApiException.class)
                .hasMessageContaining("resultCode=22");
    }
}
