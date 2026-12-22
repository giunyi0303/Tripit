package com.tripit.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.Map;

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

/** 매물을 수정할 때 이용 장소를 바꾸거나 그대로 둘 수 있는지 */
@SpringBootTest(properties = "tripit.product-photo.initial-delay=PT1H")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MyProductLocationApiTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    private long productId;

    @BeforeEach
    void setUp() {
        clear();
        jdbc.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR \"com.tripit.support.TestFixtures.utcTimestamp\"");
        jdbc.update("INSERT INTO members (login_id, password_hash, email, nickname, created_at) VALUES ('placeseller', '{noop}x', 'placeseller@tripit.example', 'p', CURRENT_TIMESTAMP)");
        long sellerId = jdbc.queryForObject("SELECT id FROM members WHERE login_id = 'placeseller'", Long.class);
        jdbc.update("""
                INSERT INTO products (title, type, region, region_name, latitude, longitude, price, usage_start_at, usage_end_at, capacity, status,
                sale_ends_at, created_at, seller_id, thumbnail_url)
                VALUES ('강릉 1박', 'STAY', 'GANGNEUNG', '강릉', 37.77, 128.95, 10000, DATEADD('DAY', 5, CURRENT_TIMESTAMP),
                DATEADD('DAY', 6, CURRENT_TIMESTAMP), 2, 'ON_SALE', DATEADD('DAY', 3, CURRENT_TIMESTAMP), CURRENT_TIMESTAMP, ?, 'https://tong.visitkorea.or.kr/old.jpg')
                """, sellerId);
        productId = jdbc.queryForObject("SELECT MAX(id) FROM products", Long.class);
    }

    @AfterEach
    void clear() {
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM members WHERE login_id = 'placeseller'");
    }

    private ResultActions update(String location) throws Exception {
        OffsetDateTime now = OffsetDateTime.now();
        String body = """
                {"title":"강릉 1박","price":9000,"capacity":2,"usageStartAt":"%s","usageEndAt":"%s","saleEndsAt":"%s"%s}
                """.formatted(now.plusDays(5), now.plusDays(6), now.plusDays(3), location);
        return mvc.perform(patch("/api/me/products/" + productId).with(user("placeseller")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private Map<String, Object> location() {
        return jdbc.queryForMap("SELECT region, region_name, latitude, longitude FROM products WHERE id = ?", productId);
    }

    @Test
    void 장소를_보내면_지역과_좌표가_바뀐다() throws Exception {
        update(",\"region\":\"BUSAN\",\"latitude\":35.16,\"longitude\":129.16").andExpect(status().isNoContent());
        Map<String, Object> row = location();
        assertThat(row.get("REGION")).isEqualTo("BUSAN");
        assertThat(row.get("REGION_NAME")).isEqualTo("부산");
        assertThat(((Number) row.get("LATITUDE")).doubleValue()).isEqualTo(35.16);
        // 예전 장소 근처 사진은 지워서 새 장소 근처 사진으로 다시 채운다
        assertThat(jdbc.queryForObject("SELECT thumbnail_url FROM products WHERE id = ?", String.class, productId)).isNull();
    }

    @Test
    void 장소를_보내지_않으면_기존_장소를_둔다() throws Exception {
        update("").andExpect(status().isNoContent());
        assertThat(location().get("REGION")).isEqualTo("GANGNEUNG");
        assertThat(jdbc.queryForObject("SELECT thumbnail_url FROM products WHERE id = ?", String.class, productId))
                .isEqualTo("https://tong.visitkorea.or.kr/old.jpg");
    }

    @Test
    void 좌표가_빠진_장소는_거절한다() throws Exception {
        update(",\"region\":\"BUSAN\"").andExpect(status().isBadRequest());
        assertThat(location().get("REGION")).isEqualTo("GANGNEUNG");
    }
}
