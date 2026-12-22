package com.tripit.ai.place;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripit.external.ExternalApiException;
import com.tripit.external.location.KakaoLocalClient;
import com.tripit.external.location.Location;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** 판매하기의 상품명으로 장소 미리 찾기. 장소 검색은 가짜로 두고, LLM은 테스트용 모의 LLM을 쓴다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PlaceSuggestApiTest {

    private static final Location HOTEL = new Location("세인트존스호텔", "강원특별자치도 강릉시 강문동 1-1", "GANGNEUNG", "강릉", 37.79, 128.92);

    @Autowired
    MockMvc mvc;
    @MockitoBean
    KakaoLocalClient kakao;

    @BeforeEach
    void setUp() {
        when(kakao.search(anyString())).thenReturn(List.of());
    }

    @Test
    void 로그인하지_않으면_401() throws Exception {
        mvc.perform(get("/api/locations/suggest").param("title", "강릉 호텔")).andExpect(status().isUnauthorized());
    }

    @Test
    void 상품명으로_바로_찾으면_TITLE() throws Exception {
        when(kakao.search("세인트존스호텔")).thenReturn(List.of(HOTEL));
        mvc.perform(get("/api/locations/suggest").param("title", "세인트존스호텔 1박").with(user("seller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("TITLE"))
                .andExpect(jsonPath("$.query").value("세인트존스호텔"))
                .andExpect(jsonPath("$.location.region").value("GANGNEUNG"));
    }

    @Test
    void 상품명으로_못_찾으면_LLM이_뽑은_검색어로_찾는다() throws Exception {
        // 모의 LLM은 수량을 빼고 앞 두 단어를 검색어로 준다
        when(kakao.search("강릉 바다")).thenReturn(List.of(HOTEL));
        mvc.perform(get("/api/locations/suggest").param("title", "강릉 바다 전망 호텔 1박").with(user("seller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("AI"))
                .andExpect(jsonPath("$.query").value("강릉 바다"))
                .andExpect(jsonPath("$.location.name").value("세인트존스호텔"));
    }

    @Test
    void 어디서도_못_찾으면_204() throws Exception {
        mvc.perform(get("/api/locations/suggest").param("title", "2인 입장권").with(user("seller")))
                .andExpect(status().isNoContent());
    }

    @Test
    void 장소_검색이_안_되면_503() throws Exception {
        when(kakao.search(anyString())).thenThrow(new ExternalApiException(ExternalApiException.Kind.NETWORK_ERROR, "키 없음"));
        mvc.perform(get("/api/locations/suggest").param("title", "강릉 호텔").with(user("seller")))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void 빈_상품명은_400() throws Exception {
        mvc.perform(get("/api/locations/suggest").param("title", " ").with(user("seller"))).andExpect(status().isBadRequest());
        verify(kakao, never()).search(anyString());
    }

    @Test
    void 수량과_상품_종류_단어를_뺀다() {
        assertThat(PlaceSuggestService.withoutCounts("제주 성산 일출봉 입장권 2인")).isEqualTo("제주 성산 일출봉");
    }
}
