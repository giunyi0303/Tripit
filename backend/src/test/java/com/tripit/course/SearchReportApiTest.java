package com.tripit.course;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "tripit.dev.login-ids=dev")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SearchReportApiTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    Clock clock;

    private LocalDate day1;

    @BeforeEach
    void setUp() {
        clear();
        day1 = LocalDate.now(clock).plusDays(10);
        insert("STAY", "강릉 호텔", day1.atTime(15, 0), day1.plusDays(1).atTime(11, 0), 120_000, 180_000, 0);
        insert("EXPERIENCE", "서핑", day1.plusDays(1).atTime(13, 0), day1.plusDays(1).atTime(15, 0), 60_000, 90_000, 1);
        insert("EXPERIENCE", "같은 시간 요가", day1.plusDays(1).atTime(14, 0), day1.plusDays(1).atTime(16, 0), 50_000, 70_000, 2);
        insert("EXPERIENCE", "비싼 요트", day1.plusDays(1).atTime(16, 0), day1.plusDays(1).atTime(18, 0), 150_000, 200_000, 3);
    }

    @AfterEach
    void clear() {
        jdbc.update("DELETE FROM courses");
        jdbc.update("DELETE FROM products");
    }

    private void insert(String type, String title, LocalDateTime start, LocalDateTime end, int price, int origin, int n) {
        jdbc.update("""
                INSERT INTO products (title, type, region, price, original_price, usage_start_at, usage_end_at,
                                      capacity, latitude, longitude, status, sale_ends_at, created_at, version)
                VALUES (?, ?, 'GANGNEUNG', ?, ?, ?, ?, 2, 37.75, ?, 'ON_SALE', ?, ?, 1)
                """, title, type, price, origin, start.minusHours(9), end.minusHours(9), 128.88 + 0.01 * n,
                start.minusDays(1), start.minusDays(9));
    }

    @Test
    void 개발자만_추천의_탐색_과정을_본다() throws Exception {
        String body = "{\"startDate\": \"%s\", \"endDate\": \"%s\", \"region\": \"GANGNEUNG\", \"budget\": 250000}"
                .formatted(day1, day1.plusDays(1));
        String response = mvc.perform(post("/api/courses/recommend").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String requestId = JsonPath.read(response, "$.requestId");

        mvc.perform(get("/api/dev/access").with(user("dev"))).andExpect(jsonPath("$.dev").value(true));
        mvc.perform(get("/api/dev/access").with(user("buyer"))).andExpect(jsonPath("$.dev").value(false));
        mvc.perform(get("/api/dev/search-report").param("requestId", requestId).with(user("buyer"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/dev/search-report").param("requestId", "rec-none").with(user("dev"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/dev/search-report").param("requestId", requestId).with(user("dev")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cacheHit").value(false))
                .andExpect(jsonPath("$.onSaleProducts").value(4))
                .andExpect(jsonPath("$.steps.length()").value(1))
                .andExpect(jsonPath("$.steps[0].relaxation").doesNotExist())
                .andExpect(jsonPath("$.steps[0].candidates").value(4))
                .andExpect(jsonPath("$.steps[0].possibleCombinations").value(15.0))
                .andExpect(jsonPath("$.steps[0].rejected[?(@.reason == 'TIME_OVERLAP')].count").value(org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.greaterThan(0))))
                .andExpect(jsonPath("$.steps[0].rejected[?(@.reason == 'BUDGET')].label").value(org.hamcrest.Matchers.hasItem("예산 초과")))
                .andExpect(jsonPath("$.selected").isNumber());

        // 같은 조건을 다시 찾으면 캐시에서 바로 가져온다
        String again = mvc.perform(post("/api/courses/recommend").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get("/api/dev/search-report").param("requestId", (String) JsonPath.read(again, "$.requestId")).with(user("dev")))
                .andExpect(jsonPath("$.cacheHit").value(true))
                .andExpect(jsonPath("$.steps.length()").value(0));
    }
}
