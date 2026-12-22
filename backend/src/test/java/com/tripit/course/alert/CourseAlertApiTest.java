package com.tripit.course.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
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
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = "tripit.dev.login-ids=dev")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CourseAlertApiTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    Clock clock;
    @Autowired
    CourseAlertService alertService;

    private LocalDate day1;

    @BeforeEach
    void setUp() {
        clear();
        // 매물 등록 SQL이 쓰는 MySQL 함수가 H2에는 없다
        jdbc.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR \"com.tripit.support.TestFixtures.utcTimestamp\"");
        for (String id : new String[] {"waiter", "seller", "dev"}) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM members WHERE login_id = ?", Integer.class, id) == 0) {
                jdbc.update("INSERT INTO members (login_id, password_hash, email, nickname, created_at) VALUES (?, '{noop}x', ?, ?, CURRENT_TIMESTAMP)",
                        id, id + "@tripit.example", id);
            }
        }
        day1 = LocalDate.now(clock).plusDays(10);
        alertService.startFromLatestProduct();
    }

    @AfterEach
    void clear() {
        jdbc.update("DELETE FROM course_alert_hits");
        jdbc.update("DELETE FROM course_alerts");
        jdbc.update("DELETE FROM course_alert_runs");
        jdbc.update("DELETE FROM notifications");
        jdbc.update("DELETE FROM courses");
        jdbc.update("DELETE FROM product_tags");
        jdbc.update("DELETE FROM products");
    }

    private ResultActions send(String loginId, String path, String body) throws Exception {
        return mvc.perform(post(path).with(user(loginId)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void register(String seller, String title, String region, double lat, double lng) throws Exception {
        register(seller, title, region, lat, lng, 20_000, 30_000);
    }

    private void register(String seller, String title, String region, double lat, double lng, int price, int originalPrice)
            throws Exception {
        send(seller, "/api/products", """
                {"title": "%s", "type": "EXPERIENCE", "price": %d, "originalPrice": %d, "capacity": 4,
                 "usageStartAt": "%sT10:00:00+09:00", "usageEndAt": "%sT12:00:00+09:00", "saleEndsAt": "%sT09:00:00+09:00",
                 "region": "%s", "latitude": %s, "longitude": %s}
                """.formatted(title, price, originalPrice, day1, day1, day1, region, lat, lng)).andExpect(status().isCreated());
    }

    private int notifications(String loginId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notifications n JOIN members m ON m.id = n.member_id WHERE m.login_id = ?",
                Integer.class, loginId);
    }

    @Test
    void courseInboxDoesNotReadPurchaseNotifications() throws Exception {
        long memberId = jdbc.queryForObject("SELECT id FROM members WHERE login_id = 'waiter'", Long.class);
        jdbc.update("""
                INSERT INTO notifications (member_id, type, title, created_at)
                VALUES (?, 'COURSE_ALERT', 'Course alert', CURRENT_TIMESTAMP),
                       (?, 'PURCHASE_REQUESTED', 'Purchase request', CURRENT_TIMESTAMP)
                """, memberId, memberId);
        long purchaseNotificationId = jdbc.queryForObject(
                "SELECT id FROM notifications WHERE type = 'PURCHASE_REQUESTED'", Long.class);

        mvc.perform(get("/api/notifications").with(user("waiter")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].type").value("COURSE_ALERT"));

        send("waiter", "/api/notifications/" + purchaseNotificationId + "/read", "")
                .andExpect(status().isNoContent());
        send("waiter", "/api/notifications/read-all", "").andExpect(status().isNoContent());

        assertThat(jdbc.queryForList("SELECT type FROM notifications WHERE read_at IS NULL", String.class))
                .containsExactly("PURCHASE_REQUESTED");
    }

    @Test
    void 조건에_맞는_매물이_올라오면_코스_알림을_보낸다() throws Exception {
        String conditions = "{\"startDate\": \"%s\", \"endDate\": \"%s\", \"region\": \"GANGNEUNG\", \"budget\": 50000}".formatted(day1, day1);
        String created = send("waiter", "/api/course-alerts", conditions)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary").value("강릉 · " + day1 + " · 5만 원 이하"))
                .andReturn().getResponse().getContentAsString();
        long alertId = ((Number) JsonPath.read(created, "$.id")).longValue();
        // 같은 조건은 다시 만들지 않는다
        send("waiter", "/api/course-alerts", conditions).andExpect(jsonPath("$.id").value(alertId));
        // 판매자 본인의 조건에는 자기 매물로 알리지 않는다
        send("seller", "/api/course-alerts", conditions).andExpect(status().isCreated());

        register("seller", "부산 요트", "BUSAN", 35.15, 129.12);
        register("seller", "강릉 서핑", "GANGNEUNG", 37.79, 128.91);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(notifications("waiter")).isEqualTo(1));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM course_alert_runs", Integer.class)).isEqualTo(2));
        assertThat(notifications("seller")).isZero();
        // 매물을 등록하면 제목으로 규칙 태그를 붙인다
        assertThat(jdbc.queryForList("SELECT t.tags FROM product_tags t JOIN products p ON p.id = t.product_id ORDER BY p.id",
                String.class)).containsExactly("바다,요트", "바다,서핑");

        mvc.perform(get("/api/notifications").with(user("waiter")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(1))
                .andExpect(jsonPath("$.items[0].type").value("COURSE_ALERT"))
                .andExpect(jsonPath("$.items[0].link").value("#/courses?alert=" + alertId))
                .andExpect(jsonPath("$.items[0].body").value(org.hamcrest.Matchers.containsString("강릉 서핑")));
        long notificationId = jdbc.queryForObject("SELECT id FROM notifications", Long.class);
        send("waiter", "/api/notifications/" + notificationId + "/read", "").andExpect(status().isNoContent());
        mvc.perform(get("/api/notifications").with(user("waiter"))).andExpect(jsonPath("$.unreadCount").value(0));

        mvc.perform(get("/api/course-alerts").with(user("waiter")))
                .andExpect(jsonPath("$[0].hitCount").value(1))
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[0].conditions.region").value("GANGNEUNG"));
        mvc.perform(get("/api/dev/course-alert-stats").param("days", "0").with(user("dev")))
                .andExpect(jsonPath("$.productsChecked").value(2))
                .andExpect(jsonPath("$.notificationsSent").value(1))
                .andExpect(jsonPath("$.openRate").value(1.0));

        // 받은 알림 지우기: 다른 회원은 못 지우고, 본인이 지우면 목록에서만 빠진다
        mvc.perform(delete("/api/notifications/" + notificationId).with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/notifications").with(user("waiter"))).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(delete("/api/notifications/" + notificationId).with(user("waiter")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/notifications").with(user("waiter")))
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.unreadCount").value(0));
        // 받은 횟수와 발송 통계는 그대로 남는다
        mvc.perform(get("/api/course-alerts").with(user("waiter"))).andExpect(jsonPath("$[0].hitCount").value(1));
        mvc.perform(get("/api/dev/course-alert-stats").param("days", "0").with(user("dev")))
                .andExpect(jsonPath("$.notificationsSent").value(1));
    }

    @Test
    void 이미_코스가_나오는_조건이면_새_매물_코스가_추천_3개에_들_때만_알린다() throws Exception {
        register("seller", "강릉 서핑", "GANGNEUNG", 37.79, 128.91, 20_000, 30_000);
        register("seller", "강릉 도자기 공방", "GANGNEUNG", 37.77, 128.90, 21_000, 30_000);
        register("seller", "강릉 아쿠아리움", "GANGNEUNG", 37.78, 128.92, 22_000, 30_000);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM course_alert_runs", Integer.class)).isEqualTo(3));
        send("waiter", "/api/course-alerts", "{\"startDate\": \"%s\", \"endDate\": \"%s\", \"region\": \"GANGNEUNG\", \"budget\": 50000}"
                .formatted(day1, day1)).andExpect(status().isCreated());

        // 지금 있는 코스보다 비싸고 할인도 적으면 알리지 않는다
        register("seller", "강릉 비싼 카약", "GANGNEUNG", 37.79, 128.93, 29_000, 30_000);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM course_alert_runs", Integer.class)).isEqualTo(4));
        assertThat(notifications("waiter")).isZero();

        // 더 싸고 할인이 큰 매물은 추천 3개에 들어 알린다
        register("seller", "강릉 반값 요트", "GANGNEUNG", 37.79, 128.94, 10_000, 40_000);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(notifications("waiter")).isEqualTo(1));
    }

    @Test
    void 조건에_안_맞으면_알리지_않는다() throws Exception {
        send("waiter", "/api/course-alerts", "{\"startDate\": \"%s\", \"endDate\": \"%s\", \"region\": \"GANGNEUNG\", \"budget\": 10000}"
                .formatted(day1, day1)).andExpect(status().isCreated());

        register("seller", "강릉 서핑", "GANGNEUNG", 37.79, 128.91);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM course_alert_runs", Integer.class)).isEqualTo(1));
        assertThat(notifications("waiter")).isZero();
    }

    @Test
    void 본인_알림만_보고_지울_수_있고_조건이_없으면_만들_수_없다() throws Exception {
        send("waiter", "/api/course-alerts", "{}").andExpect(status().isBadRequest());
        String created = send("waiter", "/api/course-alerts", "{\"region\": \"JEJU\", \"nights\": 1}")
                .andExpect(jsonPath("$.summary").value("제주 · 1박 2일"))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();

        mvc.perform(get("/api/course-alerts/" + id).with(user("seller"))).andExpect(status().isNotFound());
        mvc.perform(delete("/api/course-alerts/" + id).with(user("seller")).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/api/course-alerts/" + id).with(user("waiter"))).andExpect(jsonPath("$.conditions.nights").value(1));
        mvc.perform(delete("/api/course-alerts/" + id).with(user("waiter")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/course-alerts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
    }
}
