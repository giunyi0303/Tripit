package com.tripit.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:purchase-request;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PurchaseRequestApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR \"com.tripit.support.TestFixtures.utcTimestamp\"");
        jdbc.update("DELETE FROM purchase_requests");
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM members");
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (1, 'seller', 'unused', 'seller@example.com', 'Seller', CURRENT_TIMESTAMP),
                       (2, 'buyer', 'unused', 'buyer@example.com', 'Buyer', CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO products (id, title, type, price, usage_start_at, usage_end_at,
                                      capacity, status, sale_ends_at, created_at, seller_id)
                VALUES (1, 'Test stay', 'STAY', 12000, TIMESTAMP '2099-02-01 00:00:00',
                        TIMESTAMP '2099-02-02 00:00:00', 2, 'ON_SALE',
                        TIMESTAMP '2099-01-01 00:00:00', CURRENT_TIMESTAMP, 1)
                """);
    }

    @Test
    void 재요청하면_기존_요청과_요청_당시_가격을_반환한다() throws Exception {
        String url = "/api/products/1/purchase-requests";
        String firstResponse = mvc.perform(post(url).with(user("buyer")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REQUESTED"))
                .andExpect(jsonPath("$.priceSnapshot").value(12000))
                .andReturn().getResponse().getContentAsString();

        jdbc.update("UPDATE products SET price = 15000 WHERE id = 1");

        String retryResponse = mvc.perform(post(url).with(user("buyer")).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(retryResponse).isEqualTo(firstResponse);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_requests", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("ON_SALE");
    }

    @Test
    void 같은_구매자가_동시에_요청해도_한_건만_저장된다() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<String> request = () -> {
            start.await(5, TimeUnit.SECONDS);
            return mvc.perform(post("/api/products/1/purchase-requests")
                            .with(user("buyer")).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REQUESTED"))
                    .andReturn().getResponse().getContentAsString();
        };

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = executor.submit(request);
            Future<String> second = executor.submit(request);

            assertThat(first.get(10, TimeUnit.SECONDS))
                    .isEqualTo(second.get(10, TimeUnit.SECONDS));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_requests", Integer.class))
                    .isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 로그인하지_않거나_CSRF_토큰이_없으면_요청을_거절한다() throws Exception {
        String url = "/api/products/1/purchase-requests";

        mvc.perform(post(url).with(csrf()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(url).with(user("buyer")))
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_requests", Integer.class))
                .isZero();
    }

    @Test
    void 본인_상품과_판매_마감_상품의_구매_요청을_거절한다() throws Exception {
        String url = "/api/products/1/purchase-requests";
        mvc.perform(post(url).with(user("seller")).with(csrf()))
                .andExpect(status().isBadRequest());

        jdbc.update("UPDATE products SET sale_ends_at = TIMESTAMP '2000-01-01 00:00:00' WHERE id = 1");

        mvc.perform(post(url).with(user("buyer")).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_requests", Integer.class)).isZero();
    }
}
