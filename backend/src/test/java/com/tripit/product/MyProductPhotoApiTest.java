package com.tripit.product;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 내 판매 목록과 상세가 대표 사진, 상품 유형, 지역 이름을 함께 돌려주는지 */
@SpringBootTest(properties = "tripit.product-photo.initial-delay=PT1H")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MyProductPhotoApiTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    private long productId;

    @BeforeEach
    void setUp() {
        clear();
        // 목록 SQL이 쓰는 MySQL 함수가 H2에는 없다
        jdbc.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR \"com.tripit.support.TestFixtures.utcTimestamp\"");
        jdbc.execute("CREATE ALIAS IF NOT EXISTS DATE_FORMAT FOR \"com.tripit.support.TestFixtures.utcDateFormat\"");
        jdbc.update("INSERT INTO members (login_id, password_hash, email, nickname, created_at) VALUES ('photoseller', '{noop}x', 'photoseller@tripit.example', 'p', CURRENT_TIMESTAMP)");
        long sellerId = jdbc.queryForObject("SELECT id FROM members WHERE login_id = 'photoseller'", Long.class);
        jdbc.update("""
                INSERT INTO products (title, type, region, region_name, price, usage_start_at, usage_end_at, capacity, status, sale_ends_at,
                created_at, seller_id, thumbnail_url)
                VALUES ('강릉 1박', 'STAY', 'GANGNEUNG', '강릉', 10000, DATEADD('DAY', 5, CURRENT_TIMESTAMP), DATEADD('DAY', 6, CURRENT_TIMESTAMP), 2,
                'ON_SALE', DATEADD('DAY', 3, CURRENT_TIMESTAMP), CURRENT_TIMESTAMP, ?, 'https://example.com/photo.jpg')
                """, sellerId);
        productId = jdbc.queryForObject("SELECT MAX(id) FROM products", Long.class);
    }

    @AfterEach
    void clear() {
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM members WHERE login_id = 'photoseller'");
    }

    @Test
    void 내_정보에_회원_ID가_들어_있다() throws Exception {
        long sellerId = jdbc.queryForObject("SELECT id FROM members WHERE login_id = 'photoseller'", Long.class);
        mvc.perform(get("/api/me").with(user("photoseller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberId").value(sellerId))
                .andExpect(jsonPath("$.loginId").value("photoseller"));
    }

    @Test
    void 목록과_상세에_사진_유형_지역이_들어_있다() throws Exception {
        mvc.perform(get("/api/me/products").with(user("photoseller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].thumbnailUrl").value("https://example.com/photo.jpg"))
                .andExpect(jsonPath("$[0].type").value("STAY"))
                .andExpect(jsonPath("$[0].regionName").value("강릉"))
                .andExpect(jsonPath("$[0].capacity").value(2))
                .andExpect(jsonPath("$[0].usageStartAt").isNotEmpty());
        mvc.perform(get("/api/me/products/" + productId).with(user("photoseller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.thumbnailUrl").value("https://example.com/photo.jpg"))
                .andExpect(jsonPath("$.regionName").value("강릉"));
    }
}
