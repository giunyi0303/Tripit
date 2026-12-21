package com.tripit.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripit.condition.ProductType;
import com.tripit.course.cache.RecommendResultStore;
import com.tripit.course.dto.FillerDto;
import com.tripit.course.saved.SavedCourseMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * 컨트롤러부터 DB까지 실제로 연결해 본다 (H2 + Mock LLM).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CourseApiIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    Clock clock;

    private LocalDate day1;

    @Autowired
    RecommendResultStore recommendStore;
    @Autowired
    SavedCourseMapper savedCourseMapper;

    private int inserted;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM products");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM members WHERE login_id = 'buyer'", Integer.class) == 0) {
            jdbc.update("INSERT INTO members (login_id, password_hash, email, nickname, created_at) "
                    + "VALUES ('buyer', '{noop}x', 'buyer@tripit.example', '구매자', CURRENT_TIMESTAMP)");
        }
        recommendStore.clearConditionCache();
        inserted = 0;
        day1 = LocalDate.now(clock).plusDays(10);
        insert(ProductType.STAY, "강릉 오션뷰 호텔", day1.atTime(15, 0), day1.plusDays(1).atTime(11, 0), 120_000, 180_000);
        insert(ProductType.EXPERIENCE, "서핑 체험", day1.plusDays(1).atTime(13, 0), day1.plusDays(1).atTime(15, 0), 60_000, 90_000);
        insert(ProductType.TICKET, "아쿠아리움", day1.plusDays(1).atTime(16, 0), day1.plusDays(1).atTime(18, 0), 20_000, 30_000);
    }

    /** course_items가 products를 참조하므로 같은 DB를 쓰는 다른 테스트가 매물을 지울 수 있게 비운다. */
    @AfterEach
    void clearCourses() {
        jdbc.update("DELETE FROM courses");
    }

    private void insert(ProductType type, String title, java.time.LocalDateTime start, java.time.LocalDateTime end,
                        int price, int origin) {
        // DB에는 UTC로 저장한다
        jdbc.update("""
                INSERT INTO products (title, type, region, price, original_price, usage_start_at, usage_end_at,
                                      capacity, latitude, longitude, status, sale_ends_at, created_at, version)
                VALUES (?, ?, 'GANGNEUNG', ?, ?, ?, ?, 2, 37.75, ?, 'ON_SALE', ?, ?, 1)
                """, title, type.name(), price, origin, start.minusHours(9), end.minusHours(9),
                128.88 + 0.01 * inserted++, start.minusDays(1), start.minusDays(9));
    }

    @Test
    void parse는_조건과_missingFields를_돌려주고_호출_로그를_남긴다() throws Exception {
        Integer before = jdbc.queryForObject("SELECT COUNT(*) FROM ai_call_logs", Integer.class);

        mvc.perform(post("/api/courses/parse")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sentence\": \"혼자 20만 원으로 강릉 가고 싶어\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conditions.people").value(1))
                .andExpect(jsonPath("$.conditions.budget").value(200000))
                .andExpect(jsonPath("$.conditions.region").value("GANGNEUNG"))
                .andExpect(jsonPath("$.missingFields[0]").value("startDate"))
                .andExpect(jsonPath("$.missingFields[1]").value("endDate"))
                .andExpect(jsonPath("$.fallback").value(false))
                .andExpect(jsonPath("$.promptVersion").value("parse_v3"));

        await().atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_call_logs", Integer.class)).isEqualTo(before + 1));
    }

    /** 로그인한 회원의 CSRF 포함 요청. */
    private static MockHttpServletRequestBuilder post(String path) {
        return MockMvcRequestBuilders.post(path).with(user("buyer")).with(csrf());
    }

    /** 비회원의 CSRF 포함 요청. */
    private static MockHttpServletRequestBuilder guestPost(String path) {
        return MockMvcRequestBuilders.post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON);
    }

    @Test
    void 로그인하지_않아도_추천받을_수_있지만_저장은_401() throws Exception {
        Integer logsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM ai_call_logs", Integer.class);
        mvc.perform(guestPost("/api/courses/parse").content("{\"sentence\": \"강릉 가고 싶어\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conditions.region").value("GANGNEUNG"));
        String body = """
                {"startDate": "%s", "endDate": "%s", "people": 2, "budget": 300000, "region": "GANGNEUNG"}
                """.formatted(day1, day1.plusDays(1));
        String response = mvc.perform(guestPost("/api/courses/recommend").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courses.length()").value(3))
                .andExpect(jsonPath("$.courses[0].items[0].lat").isNumber())
                .andExpect(jsonPath("$.courses[0].items[0].lng").isNumber())
                .andReturn().getResponse().getContentAsString();
        String requestId = com.jayway.jsonpath.JsonPath.read(response, "$.requestId");
        long productId = ((Number) com.jayway.jsonpath.JsonPath.read(response, "$.courses[0].items[0].productId")).longValue();

        mvc.perform(guestPost("/api/courses/reasons").content("{\"requestId\": \"%s\"}".formatted(requestId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reasons.length()").value(3));
        mvc.perform(guestPost("/api/courses/replace")
                        .content("{\"requestId\": \"%s\", \"rank\": 1, \"productId\": %d}".formatted(requestId, productId)))
                .andExpect(status().is(org.hamcrest.Matchers.oneOf(200, 404)));
        mvc.perform(guestPost("/api/courses/edit")
                        .content("{\"requestId\": \"%s\", \"rank\": 1, \"sentence\": \"숙소 더 싼 걸로\"}".formatted(requestId)))
                .andExpect(status().is(org.hamcrest.Matchers.oneOf(200, 404)));
        mvc.perform(guestPost("/api/courses/edit")
                        .content("{\"requestId\": \"%s\", \"rank\": 1, \"sentence\": \"고마워\"}".formatted(requestId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("예:")));
        mvc.perform(guestPost("/api/courses/tradeoffs").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentCourses").value(3))
                .andExpect(jsonPath("$.suggestions.length()").value(0));
        mvc.perform(guestPost("/api/courses").content("{\"requestId\": \"%s\", \"rank\": 1}".formatted(requestId)))
                .andExpect(status().isUnauthorized());
        mvc.perform(MockMvcRequestBuilders.get("/api/courses/me")).andExpect(status().isUnauthorized());
        mvc.perform(MockMvcRequestBuilders.post("/api/courses/recommend").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());

        // ai_call_logs.member_id는 필수라 비회원 호출은 DB에 남기지 않는다
        Thread.sleep(300);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_call_logs", Integer.class)).isEqualTo(logsBefore);
    }

    @Test
    void parse_빈_문장은_400() throws Exception {
        mvc.perform(post("/api/courses/parse")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sentence\": \"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void recommend는_코스를_최대_3개_돌려준다() throws Exception {
        String body = """
                {"startDate": "%s", "endDate": "%s", "people": 2, "budget": 300000, "region": "GANGNEUNG",
                 "productTypes": [], "preferences": ["바다"], "flexibleDays": 0}
                """.formatted(day1, day1.plusDays(1));

        mvc.perform(post("/api/courses/recommend").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId").exists())
                .andExpect(jsonPath("$.courses.length()").value(3))
                .andExpect(jsonPath("$.courses[0].rank").value(1))
                .andExpect(jsonPath("$.courses[0].startDate").value(day1.toString()))
                .andExpect(jsonPath("$.courses[0].items.length()").value(3)) // 숙소 + 서핑 + 아쿠아리움
                .andExpect(jsonPath("$.courses[0].items[0].type").value("STAY"))
                .andExpect(jsonPath("$.courses[0].totalPrice").value(200000))
                .andExpect(jsonPath("$.courses[0].items[0].version").value(1))
                .andExpect(jsonPath("$.courses[*].items[?(@.type == 'STAY')].startAt", hasItem(day1 + "T15:00")))
                .andExpect(jsonPath("$.courses[*].totalPrice", everyItem(lessThanOrEqualTo(300000))))
                .andExpect(jsonPath("$.courses[0].fillers.length()").value(0))
                .andExpect(jsonPath("$.courses[0].travelEstimated").value(true)) // 카카오모빌리티 키 없음 → 직선거리 추정
                .andExpect(jsonPath("$.courses[0].region").value("GANGNEUNG"))
                .andExpect(jsonPath("$.courses[0].items[0].travelMinutesFromPrev").doesNotExist())
                .andExpect(jsonPath("$.courses[0].items[1].travelMinutesFromPrev").isNumber())
                .andExpect(jsonPath("$.fallback").value(false))
                .andExpect(jsonPath("$.relaxed").doesNotExist());
    }

    @Test
    void reasons는_코스마다_추천_이유를_돌려주고_호출_로그를_남긴다() throws Exception {
        String body = """
                {"startDate": "%s", "endDate": "%s", "people": 2, "budget": 300000, "region": "GANGNEUNG"}
                """.formatted(day1, day1.plusDays(1));
        String response = mvc.perform(post("/api/courses/recommend").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String requestId = com.jayway.jsonpath.JsonPath.read(response, "$.requestId");
        Integer before = jdbc.queryForObject("SELECT COUNT(*) FROM ai_call_logs WHERE call_type = 'REASON'", Integer.class);

        mvc.perform(post("/api/courses/reasons").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\": \"%s\"}".formatted(requestId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId").value(requestId))
                .andExpect(jsonPath("$.promptVersion").value("reason_v2"))
                .andExpect(jsonPath("$.reasons.length()").value(3))
                .andExpect(jsonPath("$.reasons[0].rank").value(1))
                .andExpect(jsonPath("$.reasons[0].reasonSource").value("LLM"))
                .andExpect(jsonPath("$.reasons[0].text", containsString("「")));

        await().atMost(Duration.ofSeconds(3)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_call_logs WHERE call_type = 'REASON'", Integer.class))
                        .isEqualTo(before + 3));
    }

    @Test
    void 추천한_매물이_수정되거나_판매_중지되면_같은_조건도_다시_추천한다() throws Exception {
        String body = """
                {"startDate": "%s", "endDate": "%s", "people": 2, "budget": 300000, "region": "GANGNEUNG"}
                """.formatted(day1, day1.plusDays(1));
        mvc.perform(post("/api/courses/recommend").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.courses[0].totalPrice").value(200000));

        jdbc.update("UPDATE products SET price = 10000, version = version + 1 WHERE title = '아쿠아리움'");
        mvc.perform(post("/api/courses/recommend").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.courses[0].totalPrice").value(190000));

        jdbc.update("UPDATE products SET status = 'STOPPED', version = version + 1 WHERE title = '아쿠아리움'");
        mvc.perform(post("/api/courses/recommend").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.courses[0].totalPrice").value(180000))
                .andExpect(jsonPath("$.courses[*].items[?(@.title == '아쿠아리움')]").isEmpty());
    }

    /** 추천받은 뒤 1등 코스를 저장하고 저장한 코스 번호를 돌려준다. */
    private int recommendAndSave() throws Exception {
        String body = """
                {"startDate": "%s", "endDate": "%s", "people": 2, "budget": 300000, "region": "GANGNEUNG"}
                """.formatted(day1, day1.plusDays(1));
        String recommended = mvc.perform(post("/api/courses/recommend").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString();
        String saved = mvc.perform(post("/api/courses").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\": \"%s\", \"rank\": 1}"
                                .formatted((String) com.jayway.jsonpath.JsonPath.read(recommended, "$.requestId"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(saved, "$.id");
    }

    private static MockHttpServletRequestBuilder get(String path, String loginId) {
        return MockMvcRequestBuilders.get(path).with(user(loginId));
    }

    @Test
    void 코스를_저장하면_목록과_상세에서_다시_볼_수_있다() throws Exception {
        int id = recommendAndSave();

        mvc.perform(get("/api/courses/me", "buyer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].title").value("강릉 1박 2일"))
                .andExpect(jsonPath("$[0].totalPrice").value(200000))
                .andExpect(jsonPath("$[0].itemCount").value(3))
                .andExpect(jsonPath("$[0].changedItemCount").value(0))
                .andExpect(jsonPath("$[0].endedItemCount").value(0))
                .andExpect(jsonPath("$[0].originalTotal").value(org.hamcrest.Matchers.greaterThanOrEqualTo(200000)));
        mvc.perform(get("/api/courses/" + id, "buyer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.people").value(2))
                .andExpect(jsonPath("$.budget").value(300000))
                .andExpect(jsonPath("$.reason").isNotEmpty())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].title").value("강릉 오션뷰 호텔"))
                .andExpect(jsonPath("$.items[0].lat").isNumber())
                .andExpect(jsonPath("$.items[0].startAt").value(day1 + "T15:00")) // DB는 UTC, 응답은 한국 시간
                .andExpect(jsonPath("$.items[*].availability", everyItem(org.hamcrest.Matchers.is("ON_SALE"))))
                .andExpect(jsonPath("$.fillers.length()").value(0));
    }

    @Test
    void 주변_장소도_함께_저장한다() throws Exception {
        int id = recommendAndSave();
        savedCourseMapper.insertFillers(id, List.of(new FillerDto("126508", "RESTAURANT", "초당 순두부", 37.79, 128.91,
                "강릉시", null, day1.atTime(17, 30), 1, 2, null, false)));

        mvc.perform(get("/api/courses/" + id, "buyer"))
                .andExpect(jsonPath("$.fillers.length()").value(1))
                .andExpect(jsonPath("$.fillers[0].title").value("초당 순두부"))
                .andExpect(jsonPath("$.fillers[0].lat").value(37.79))
                .andExpect(jsonPath("$.fillers[0].seq").value(2))
                .andExpect(jsonPath("$.fillers[0].travelMinutesFromPrev").isNumber()) // 바로 앞 호텔에서
                .andExpect(jsonPath("$.fillers[0].travelMinutesEstimated").value(true))
                .andExpect(jsonPath("$.items[0].travelMinutesFromPrev").isEmpty()) // 첫날 첫 장소
                .andExpect(jsonPath("$.items[1].travelMinutesFromPrev").isNumber()); // 다음 날 첫 장소는 호텔에서
    }

    @Test
    void 저장한_뒤_바뀐_매물을_알려준다() throws Exception {
        int id = recommendAndSave();
        jdbc.update("UPDATE products SET price = 50000, version = version + 1 WHERE title = '서핑 체험'");
        jdbc.update("UPDATE products SET status = 'STOPPED', version = version + 1 WHERE title = '아쿠아리움'");

        mvc.perform(get("/api/courses/me", "buyer"))
                .andExpect(jsonPath("$[0].changedItemCount").value(2)) // 가격이 바뀐 매물 + 판매 중지된 매물
                .andExpect(jsonPath("$[0].endedItemCount").value(1)); // 그중 판매가 끝난 것은 판매 중지된 매물뿐
        mvc.perform(get("/api/courses/" + id, "buyer"))
                .andExpect(jsonPath("$.totalPrice").value(200000)) // 저장할 때 가격 그대로
                .andExpect(jsonPath("$.items[0].availability").value("ON_SALE"))
                .andExpect(jsonPath("$.items[1].availability").value("CHANGED"))
                .andExpect(jsonPath("$.items[1].price").value(60000))
                .andExpect(jsonPath("$.items[1].currentPrice").value(50000))
                .andExpect(jsonPath("$.items[2].availability").value("ENDED"));
    }

    @Test
    void 판매가_끝난_매물은_남은_일정을_두고_다른_매물로_바꿔_적용한다() throws Exception {
        int id = recommendAndSave();
        jdbc.update("UPDATE products SET status = 'STOPPED', version = version + 1 WHERE title = '아쿠아리움'");
        insert(ProductType.TICKET, "야경 전망대", day1.plusDays(1).atTime(16, 0), day1.plusDays(1).atTime(18, 0), 15_000, 30_000);
        // 더 싸고 할인도 크지만 판 매물(이용권)과 유형이 달라 뒤로 간다
        insert(ProductType.EXPERIENCE, "도자기 공방", day1.plusDays(1).atTime(16, 0), day1.plusDays(1).atTime(18, 0), 5_000, 30_000);

        String found = mvc.perform(post("/api/courses/" + id + "/repair"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soldTitles[0]").value("아쿠아리움"))
                .andExpect(jsonPath("$.previousPrice").value(200000))
                .andExpect(jsonPath("$.courses[0].items[*].title",
                        org.hamcrest.Matchers.containsInAnyOrder("강릉 오션뷰 호텔", "서핑 체험", "야경 전망대")))
                .andExpect(jsonPath("$.courses[0].totalPrice").value(195000))
                .andExpect(jsonPath("$.courses[1].items[*].title", org.hamcrest.Matchers.hasItem("도자기 공방")))
                .andReturn().getResponse().getContentAsString();

        mvc.perform(post("/api/courses/" + id + "/repair/apply").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\": \"%s\", \"rank\": 1}"
                                .formatted((String) com.jayway.jsonpath.JsonPath.read(found, "$.requestId"))))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/courses/" + id, "buyer"))
                .andExpect(jsonPath("$.totalPrice").value(195000))
                .andExpect(jsonPath("$.items[*].title",
                        org.hamcrest.Matchers.containsInAnyOrder("강릉 오션뷰 호텔", "서핑 체험", "야경 전망대")))
                .andExpect(jsonPath("$.items[*].availability", everyItem(org.hamcrest.Matchers.is("ON_SALE"))));
        mvc.perform(get("/api/courses/me", "buyer")).andExpect(jsonPath("$[0].changedItemCount").value(0));
        // 판매가 끝난 매물이 없으면 찾지 않는다
        mvc.perform(post("/api/courses/" + id + "/repair")).andExpect(status().isBadRequest());
    }

    @Test
    void 다른_회원의_코스는_조회도_삭제도_할_수_없다() throws Exception {
        int id = recommendAndSave();
        if (jdbc.queryForObject("SELECT COUNT(*) FROM members WHERE login_id = 'other'", Integer.class) == 0) {
            jdbc.update("INSERT INTO members (login_id, password_hash, email, nickname, created_at) "
                    + "VALUES ('other', '{noop}x', 'other@tripit.example', '다른 회원', CURRENT_TIMESTAMP)");
        }

        mvc.perform(get("/api/courses/me", "other")).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/courses/" + id, "other"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        mvc.perform(MockMvcRequestBuilders.delete("/api/courses/" + id).with(user("other")).with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM courses", Integer.class)).isEqualTo(1);
    }

    @Test
    void 코스를_삭제하면_일정도_함께_지워진다() throws Exception {
        int id = recommendAndSave();

        mvc.perform(MockMvcRequestBuilders.delete("/api/courses/" + id).with(user("buyer")).with(csrf()))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM courses", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM course_items", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products", Integer.class)).isEqualTo(3);
        mvc.perform(get("/api/courses/" + id, "buyer")).andExpect(status().isNotFound());
    }

    @Test
    void 추천_결과에_없는_코스는_저장할_수_없다() throws Exception {
        mvc.perform(post("/api/courses").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\": \"rec-unknown\", \"rank\": 1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RECOMMEND_RESULT_NOT_FOUND"));
        mvc.perform(post("/api/courses").contentType(MediaType.APPLICATION_JSON).content("{\"rank\": 0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.length()").value(2));
        mvc.perform(MockMvcRequestBuilders.get("/api/courses/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void reasons_없는_requestId는_404() throws Exception {
        mvc.perform(post("/api/courses/reasons").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\": \"rec-unknown\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RECOMMEND_RESULT_NOT_FOUND"));
    }

    @Test
    void recommend는_잘못된_필드를_모두_알려준다() throws Exception {
        mvc.perform(post("/api/courses/recommend")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"people\": 0, \"budget\": 0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.length()").value(2));
    }
}
