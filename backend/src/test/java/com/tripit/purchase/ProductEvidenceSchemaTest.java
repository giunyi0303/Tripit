package com.tripit.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:evidence-schema;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProductEvidenceSchemaTest {

    private static final String URL = "/api/me/products/1/evidence";
    private static final String VALID_BODY = """
            {"evidenceReference":"demo-evidence-1","usageDate":"2099-02-02",
             "people":2,"transferMethod":"예약자 변경"}
            """;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MockMvc mvc;

    @BeforeEach
    void 상품을_준비한다() {
        jdbc.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR \"com.tripit.support.TestFixtures.utcTimestamp\"");
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (1, 'seller', 'unused', 'seller@example.com', '판매자', CURRENT_TIMESTAMP),
                       (2, 'other', 'unused', 'other@example.com', '다른 회원', CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO products (id, title, type, price, usage_start_at, usage_end_at,
                                      capacity, status, sale_ends_at, created_at, seller_id)
                VALUES (1, '시연 숙소', 'STAY', 12000, TIMESTAMP '2099-02-01 16:00:00',
                        TIMESTAMP '2099-02-02 00:00:00', 2, 'ON_SALE',
                        TIMESTAMP '2099-01-01 00:00:00', CURRENT_TIMESTAMP, 1)
                """);
    }

    @Test
    void 필수_정보가_있으면_검토_대기로_저장한다() {
        증빙을_저장한다("demo-evidence-1", 2, "예약자 변경");

        assertThat(jdbc.queryForObject(
                "SELECT status FROM product_evidence_reviews WHERE product_id = 1", String.class
        )).isEqualTo("PENDING");
    }

    @Test
    void 양도_방법이_비어_있으면_저장할_수_없다() {
        assertThatThrownBy(() -> 증빙을_저장한다("demo-evidence-1", 2, "   "))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 검토자와_검토_시각_없이_승인할_수_없다() {
        증빙을_저장한다("demo-evidence-1", 2, "예약자 변경");

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE product_evidence_reviews SET status = 'APPROVED' WHERE product_id = 1"
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 판매자가_한국시간_이용일과_일치하는_증빙을_제출한다() throws Exception {
        mvc.perform(put(URL).with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject(
                "SELECT status FROM product_evidence_reviews WHERE product_id = 1", String.class
        )).isEqualTo("PENDING");
    }

    @Test
    void 필수_항목_누락과_상품_정보_불일치를_거절한다() throws Exception {
        mvc.perform(put(URL).with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(URL).with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("2099-02-02", "2099-02-01")))
                .andExpect(status().isBadRequest());
        mvc.perform(put(URL).with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("\"people\":2", "\"people\":3")))
                .andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_evidence_reviews", Integer.class)).isZero();
    }

    @Test
    void 다른_회원의_상품에는_증빙을_제출할_수_없다() throws Exception {
        mvc.perform(put(URL).with(user("other")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isNotFound());
    }

    @Test
    void 보완_요청_후_재제출하면_검토_대기로_돌아간다() throws Exception {
        증빙을_저장한다("demo-old", 2, "예약자 변경");
        jdbc.update("""
                UPDATE product_evidence_reviews
                SET status = 'NEEDS_CHANGES', reviewer_id = 2,
                    reviewed_at = CURRENT_TIMESTAMP, review_reason = '날짜 확인 필요'
                WHERE product_id = 1
                """);

        mvc.perform(put(URL).with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForMap("""
                SELECT status, reviewer_id, reviewed_at, review_reason, evidence_reference
                FROM product_evidence_reviews WHERE product_id = 1
                """))
                .containsEntry("status", "PENDING")
                .containsEntry("reviewer_id", null)
                .containsEntry("reviewed_at", null)
                .containsEntry("review_reason", null)
                .containsEntry("evidence_reference", "demo-evidence-1");
    }

    private void 증빙을_저장한다(String reference, int people, String transferMethod) {
        jdbc.update("""
                INSERT INTO product_evidence_reviews (
                    product_id, evidence_reference, usage_date, people, transfer_method, submitted_at
                ) VALUES (1, ?, DATE '2099-02-01', ?, ?, CURRENT_TIMESTAMP)
                """, reference, people, transferMethod);
    }
}
