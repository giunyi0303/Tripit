package com.tripit.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripit.config.NotificationWebSocketHandler;
import com.tripit.support.TestFixtures;

import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:purchase-request;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "tripit.purchase.transfer-reminder-cron=-",
        "tripit.purchase.reservation-expiration-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PurchaseRequestApiTest {

    @Autowired
    PurchaseIssuePenaltyMapper issuePenalties;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PurchaseRequestService purchaseRequestService;

    @Autowired
    PurchasePaymentService purchasePaymentService;

    @Autowired
    PurchaseTransferReminder transferReminder;

    @Autowired
    PurchaseReservationExpiration reservationExpiration;

    @Autowired
    TransactionTemplate transactionTemplate;

    @MockitoSpyBean
    NotificationWebSocketHandler socketHandler;

    @MockitoBean
    TossCardPaymentClient toss;

    @ParameterizedTest
    @CsvSource({"0,0", "2,0", "3,1", "9,1", "10,2", "29,2", "30,3"})
    void 거래_점수에_따라_클립_단계가_정해진다(int count, int clips) throws Exception {
        for (int index = 0; index < count; index++) {
            요청을_저장한다(100 + index, 2);
            jdbc.update("UPDATE purchase_requests SET status = 'COMPLETED' WHERE id = ?", 100 + index);
        }
        mvc.perform(get("/api/members/1/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tradeScore").value(count))
                .andExpect(jsonPath("$.clipCount").value(clips));
        mvc.perform(get("/api/members/2/profile"))
                .andExpect(jsonPath("$.tradeScore").value(count));
    }

    @Test
    void 신고_감점은_중복되지_않고_운영자가_사유를_남겨_취소하면_복구된다() throws Exception {
        운영_테스트용_신고를_접수한다();
        MockHttpSession operator = 운영자로_로그인한다();
        jdbc.update("UPDATE purchase_issue_reports SET status = 'REFUND_APPROVED' WHERE request_id = 10");
        issuePenalties.record(10);
        issuePenalties.record(10);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_issue_penalties", Integer.class)).isEqualTo(1);
        mvc.perform(get("/api/members/1/profile"))
                .andExpect(jsonPath("$.tradeScore").value(0));
        mvc.perform(get("/api/members/2/profile"))
                .andExpect(jsonPath("$.tradeScore").value(1));
        String url = "/api/admin/purchase-issues/10/penalty-reversal";
        mvc.perform(post(url).with(user("buyer")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"판단 정정\"}")).andExpect(status().isForbidden());
        mvc.perform(post(url).session(operator).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"   \"}")).andExpect(status().isBadRequest());
        mvc.perform(post(url).session(operator).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"판단 정정\"}")).andExpect(status().isNoContent());
        mvc.perform(get("/api/members/1/profile"))
                .andExpect(jsonPath("$.tradeScore").value(1));
        assertThat(jdbc.queryForObject("SELECT reversed_by FROM purchase_issue_penalties WHERE request_id=10", Long.class))
                .isEqualTo(3L);
        jdbc.update("UPDATE purchase_requests SET status='CANCELED' WHERE id=10");
        jdbc.update("UPDATE purchase_issue_reports SET status='REFUNDED' WHERE request_id=10");
        mvc.perform(get("/api/members/2/profile")).andExpect(jsonPath("$.tradeScore").value(0));
    }

    @Test
    void 공개_프로필은_닉네임과_공개_거래_정보를_제공한다() throws Exception {
        mvc.perform(get("/api/members/1/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("Seller"))
                .andExpect(jsonPath("$.loginId").doesNotExist())
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        jdbc.update("UPDATE members SET status = 'WITHDRAWN' WHERE id = 1");
        mvc.perform(get("/api/members/1/profile")).andExpect(status().isNotFound());
    }

    @Test
    void 프로필_판매_횟수는_전액_환불을_제외하고_가입월은_한국_시간으로_표시한다() throws Exception {
        jdbc.update("UPDATE members SET created_at = TIMESTAMP '2026-01-31 16:00:00' WHERE id = 1");
        완료된_구매_거래를_저장한다();

        mvc.perform(get("/api/members/1/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completedSales").value(1))
                .andExpect(jsonPath("$.joinedYear").value(2026))
                .andExpect(jsonPath("$.joinedMonth").value(2));
        mvc.perform(get("/api/members/2/profile"))
                .andExpect(jsonPath("$.completedSales").value(0));

        jdbc.update("""
                INSERT INTO purchase_issue_reports (request_id, reason, description, status, created_at)
                VALUES (10, 'OTHER', 'Refunded sale', 'REFUNDED', CURRENT_TIMESTAMP)
                """);
        mvc.perform(get("/api/members/1/profile"))
                .andExpect(jsonPath("$.completedSales").value(0));
    }

    @Test
    void 거래_내역에_프로필_식별자를_제공하고_당사자만_채팅을_연결한다() throws Exception {
        완료된_구매_거래를_저장한다();
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].sellerId").value(1));
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].buyerId").value(2));
        String url = "/api/me/purchase-requests/10/chat-room";
        mvc.perform(post(url).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(url).with(user("seller")).with(csrf())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_rooms", Integer.class)).isEqualTo(1);
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'other', 'unused', 'other@example.com', 'Other', CURRENT_TIMESTAMP)
                """);
        mvc.perform(post(url).with(user("other")).with(csrf())).andExpect(status().isNotFound());
    }

    @BeforeEach
    void setUp() {
        jdbc.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR \"com.tripit.support.TestFixtures.utcTimestamp\"");
        jdbc.execute("CREATE ALIAS IF NOT EXISTS DATE_FORMAT FOR \"com.tripit.support.TestFixtures.utcDateFormat\"");
        jdbc.update("DELETE FROM chat_messages");
        jdbc.update("DELETE FROM chat_rooms");
        jdbc.update("DELETE FROM notifications");
        jdbc.update("DELETE FROM purchase_transfers");
        jdbc.update("DELETE FROM purchase_payments");
        jdbc.update("DELETE FROM purchase_issue_reports");
        jdbc.update("DELETE FROM purchase_requests");
        jdbc.update("DELETE FROM electronic_tickets");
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

    @ParameterizedTest
    @CsvSource({"ACCEPTED", "PAID", "TRANSFERRED"})
    void 진행_중인_거래가_있으면_구매자와_판매자_모두_탈퇴할_수_없다(String purchaseStatus) throws Exception {
        탈퇴용_비밀번호를_설정한다();
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE purchase_requests SET status = ? WHERE id = 10", purchaseStatus);
        jdbc.update("UPDATE products SET status = 'RESERVED' WHERE id = 1");

        for (String loginId : new String[]{"buyer", "seller"}) {
            mvc.perform(회원_탈퇴_요청(loginId, true))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ONGOING_PURCHASE"));
            assertThat(회원_상태를_조회한다(loginId)).isEqualTo("ACTIVE");
        }
        assertThat(구매_요청_상태를_조회한다(10)).isEqualTo(purchaseStatus);
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("RESERVED");
    }

    @Test
    void 결제_취소가_처리_중인_동안에도_탈퇴를_막는다() throws Exception {
        탈퇴용_비밀번호를_설정한다();
        요청을_저장한다(10, 2);
        jdbc.update("""
                UPDATE purchase_requests SET status = 'PAID', cancellation_requested_at = CURRENT_TIMESTAMP
                WHERE id = 10
                """);

        mvc.perform(회원_탈퇴_요청("buyer", false))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ONGOING_PURCHASE"));
        assertThat(회원_상태를_조회한다("buyer")).isEqualTo("ACTIVE");
    }

    @ParameterizedTest
    @CsvSource({"REQUESTED", "COMPLETED", "CANCELED", "REJECTED", "EXPIRED"})
    void 수락_전이거나_종료된_요청만_있으면_탈퇴할_수_있다(String purchaseStatus) throws Exception {
        탈퇴용_비밀번호를_설정한다();
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE purchase_requests SET status = ? WHERE id = 10", purchaseStatus);

        mvc.perform(회원_탈퇴_요청("buyer", false)).andExpect(status().isNoContent());
        assertThat(회원_상태를_조회한다("buyer")).isEqualTo("WITHDRAWN");
        assertThat(구매_요청_상태를_조회한다(10)).isEqualTo(purchaseStatus);
    }

    @Test
    void 구매자가_먼저_탈퇴하면_판매자는_남아_있는_요청을_수락할_수_없다() throws Exception {
        탈퇴용_비밀번호를_설정한다();
        요청을_저장한다(10, 2);
        mvc.perform(회원_탈퇴_요청("buyer", false)).andExpect(status().isNoContent());

        mvc.perform(post("/api/me/purchase-requests/10/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(구매_요청_상태를_조회한다(10)).isEqualTo("REQUESTED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("ON_SALE");
    }

    @Test
    void 진행_중인_거래가_없는_판매자의_매물_내림_확인은_유지한다() throws Exception {
        탈퇴용_비밀번호를_설정한다();
        mvc.perform(회원_탈퇴_요청("seller", false)).andExpect(status().isConflict());
        assertThat(회원_상태를_조회한다("seller")).isEqualTo("ACTIVE");

        mvc.perform(회원_탈퇴_요청("seller", true)).andExpect(status().isNoContent());
        assertThat(회원_상태를_조회한다("seller")).isEqualTo("WITHDRAWN");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("STOPPED");
    }

    @ParameterizedTest
    @CsvSource({"buyer", "seller"})
    void 탈퇴와_구매_수락이_동시에_들어오면_한_쪽만_성공한다(String loginId) throws Exception {
        탈퇴용_비밀번호를_설정한다();
        요청을_저장한다(10, 2);
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> withdrawal = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(회원_탈퇴_요청(loginId, true)).andReturn().getResponse().getStatus();
            });
            Future<Integer> acceptance = executor.submit(() -> 동시에_수락한다(start, 10));
            int withdrawalStatus = withdrawal.get(10, TimeUnit.SECONDS);
            int acceptanceStatus = acceptance.get(10, TimeUnit.SECONDS);
            if (withdrawalStatus == 204) {
                assertThat(acceptanceStatus).isIn(403, 409);
                assertThat(회원_상태를_조회한다(loginId)).isEqualTo("WITHDRAWN");
                assertThat(구매_요청_상태를_조회한다(10)).isEqualTo("REQUESTED");
            } else {
                assertThat(withdrawalStatus).isEqualTo(409);
                assertThat(acceptanceStatus).isEqualTo(204);
                assertThat(회원_상태를_조회한다(loginId)).isEqualTo("ACTIVE");
                assertThat(구매_요청_상태를_조회한다(10)).isEqualTo("ACCEPTED");
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private void 탈퇴용_비밀번호를_설정한다() {
        jdbc.update("UPDATE members SET password_hash = '{noop}test-password'");
    }

    private MockHttpServletRequestBuilder 회원_탈퇴_요청(String loginId, boolean confirmListingClosure) {
        return post("/api/me/withdrawal").with(user(loginId)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"currentPassword":"test-password","confirmListingClosure":%s}
                        """.formatted(confirmListingClosure));
    }

    private String 회원_상태를_조회한다(String loginId) {
        return jdbc.queryForObject("SELECT status FROM members WHERE login_id = ?", String.class, loginId);
    }

    @Test
    void 본인만_수락_전_요청을_철회하고_판매자에게_한_번만_알린다() throws Exception {
        요청을_저장한다(10, 2);
        String url = "/api/me/purchase-requests/10/withdraw";
        mvc.perform(post(url).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(url).with(user("seller")).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post(url).with(user("buyer"))).andExpect(status().isForbidden());
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isNoContent());
        }

        assertThat(구매_요청_상태를_조회한다(10)).isEqualTo("CANCELED");
        assertThat(jdbc.queryForObject("SELECT version FROM products WHERE id = 1", Integer.class)).isZero();
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value("WITHDRAWN"));
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].status").value("WITHDRAWN"));
        mvc.perform(get("/api/me/purchase-notifications").with(user("seller")))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("PURCHASE_WITHDRAWN"));
        verify(socketHandler).sendPurchaseNotification("seller", 10L);
        verifyNoInteractions(toss);
    }

    @Test
    void 수락되지_않은_요청을_철회해도_다른_구매자의_예약은_유지한다() throws Exception {
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'other-buyer', 'unused', 'other@example.com', 'Other', CURRENT_TIMESTAMP)
                """);
        요청을_저장한다(10, 2);
        요청을_저장한다(11, 3);
        mvc.perform(post("/api/me/purchase-requests/11/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/me/purchase-requests/10/withdraw").with(user("buyer")).with(csrf()))
                .andExpect(status().isNoContent());

        assertThat(구매_요청_상태를_조회한다(11)).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("RESERVED");
        verifyNoInteractions(toss);
    }

    @ParameterizedTest
    @CsvSource({"false,ON_SALE", "true,EXPIRED"})
    void 결제_전_예약을_철회하면_판매_기한에_맞춰_상품_상태를_바꾼다(boolean saleEnded, String productStatus)
            throws Exception {
        String orderId = 결제를_준비한다();
        if (saleEnded) {
            jdbc.update("UPDATE products SET sale_ends_at = ? WHERE id = 1", LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        }
        when(toss.findPaymentByOrderId(orderId)).thenReturn(Optional.empty());
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/me/purchase-requests/10/withdraw").with(user("buyer")).with(csrf()))
                    .andExpect(status().isNoContent());
        }
        mvc.perform(post("/api/me/purchase-requests/10/payment").with(user("buyer")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(결제_본문(orderId, 12000)))
                .andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo(productStatus);
        assertThat(jdbc.queryForObject("SELECT version FROM products WHERE id = 1", Integer.class)).isEqualTo(2);
        verify(toss).findPaymentByOrderId(orderId);
    }

    @Test
    void 결제사에서_승인한_주문은_철회하지_않고_결제_상태를_복구한다() throws Exception {
        String orderId = 결제를_준비한다();
        when(toss.findPaymentByOrderId(orderId)).thenReturn(Optional.of(
                new TossCardPaymentClient.Approval("payment-key", orderId, 12000, "KRW", "DONE")));
        mvc.perform(post("/api/me/purchase-requests/10/withdraw").with(user("buyer")).with(csrf()))
                .andExpect(status().isConflict());

        assertThat(구매_요청_상태를_조회한다(10)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("RESERVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'PURCHASE_WITHDRAWN'",
                Integer.class)).isZero();
    }

    @Test
    void 결제_승인과_철회가_동시에_들어오면_한_쪽만_성공한다() throws Exception {
        String orderId = 결제를_준비한다();
        when(toss.findPaymentByOrderId(orderId)).thenReturn(Optional.empty());
        when(toss.confirm(new TossCardPaymentClient.Confirmation("payment-key", orderId, 12000)))
                .thenReturn(new TossCardPaymentClient.Approval("payment-key", orderId, 12000, "KRW", "DONE"));
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> withdrawal = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post("/api/me/purchase-requests/10/withdraw").with(user("buyer")).with(csrf()))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> payment = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post("/api/me/purchase-requests/10/payment").with(user("buyer")).with(csrf())
                                .contentType(MediaType.APPLICATION_JSON).content(결제_본문(orderId, 12000)))
                        .andReturn().getResponse().getStatus();
            });
            int withdrawalStatus = withdrawal.get(10, TimeUnit.SECONDS);
            assertThat(new int[]{withdrawalStatus, payment.get(10, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(204, 409);
            boolean withdrew = withdrawalStatus == 204;
            assertThat(구매_요청_상태를_조회한다(10)).isEqualTo(withdrew ? "CANCELED" : "PAID");
            assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class))
                    .isEqualTo(withdrew ? "ON_SALE" : "RESERVED");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 수락하면_결제_기한을_저장하고_다시_수락해도_기한이_늘어나지_않는다() throws Exception {
        long id = 새_구매_요청을_수락한다();
        LocalDateTime acceptedAt = jdbc.queryForObject("SELECT updated_at FROM purchase_requests WHERE id = ?",
                LocalDateTime.class, id);
        LocalDateTime deadline = 결제_기한을_조회한다(id);
        assertThat(deadline).isBetween(acceptedAt.plusHours(24).minusSeconds(1), acceptedAt.plusHours(24).plusSeconds(1));
        mvc.perform(post("/api/me/purchase-requests/{id}/accept", id).with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(결제_기한을_조회한다(id)).isEqualTo(deadline);
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].paymentDueAt").isString());
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].paymentDueAt").isString());
    }

    @Test
    void 결제_기한은_판매_마감보다_늦을_수_없다() throws Exception {
        LocalDateTime saleDeadline = LocalDateTime.now(ZoneOffset.UTC).plusHours(2).withNano(0);
        jdbc.update("UPDATE products SET sale_ends_at = ? WHERE id = 1", saleDeadline);
        long id = 새_구매_요청을_수락한다();
        assertThat(결제_기한을_조회한다(id)).isEqualTo(saleDeadline);
        reservationExpiration.expireUnpaidReservations();
        assertThat(구매_요청_상태를_조회한다(id)).isEqualTo("ACCEPTED");
    }

    @Test
    void 미결제_예약이_만료되면_결제를_막고_상품을_한_번만_다시_판매한다() throws Exception {
        long id = 새_구매_요청을_수락한다();
        결제_기한을_과거로_설정한다(id);

        mvc.perform(post("/api/me/purchase-requests/{id}/payment/prepare", id).with(user("buyer")).with(csrf()))
                .andExpect(status().isConflict());
        reservationExpiration.expireUnpaidReservations();
        reservationExpiration.expireUnpaidReservations();

        assertThat(구매_요청_상태를_조회한다(id)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("ON_SALE");
        assertThat(jdbc.queryForObject("SELECT version FROM products WHERE id = 1", Integer.class)).isEqualTo(2);
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value("EXPIRED"));
    }

    @Test
    void 결제_기한이_없는_기존_예약도_판매_마감이_지나면_만료된다() throws Exception {
        long id = 새_구매_요청을_수락한다();
        jdbc.update("UPDATE purchase_requests SET reservation_expires_at = NULL WHERE id = ?", id);
        jdbc.update("UPDATE products SET sale_ends_at = ? WHERE id = 1", LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5));

        reservationExpiration.expireUnpaidReservations();

        assertThat(구매_요청_상태를_조회한다(id)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("EXPIRED");
    }

    @Test
    void 토스에서_승인된_결제를_복구하고_예약을_유지한다() throws Exception {
        long id = 새_구매_요청을_수락한다();
        jdbc.update("INSERT INTO purchase_payments (request_id, order_id, amount) VALUES (?, 'test-order', 12000)", id);
        결제_기한을_과거로_설정한다(id);
        when(toss.findPaymentByOrderId("test-order")).thenReturn(Optional.of(
                new TossCardPaymentClient.Approval("payment-key", "test-order", 12000, "KRW", "DONE")));

        reservationExpiration.expireUnpaidReservations();
        reservationExpiration.expireUnpaidReservations();

        assertThat(구매_요청_상태를_조회한다(id)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("RESERVED");
        assertThat(jdbc.queryForObject("SELECT payment_key FROM purchase_payments WHERE request_id = ?",
                String.class, id)).isEqualTo("payment-key");
        verify(toss).findPaymentByOrderId("test-order");
    }

    @Test
    void 결제_상태가_불확실하면_예약_해제_전에_다시_확인한다() throws Exception {
        long id = 새_구매_요청을_수락한다();
        jdbc.update("INSERT INTO purchase_payments (request_id, order_id, amount) VALUES (?, 'test-order', 12000)", id);
        결제_기한을_과거로_설정한다(id);
        when(toss.findPaymentByOrderId("test-order"))
                .thenReturn(Optional.of(new TossCardPaymentClient.Approval("payment-key", "test-order", 12000, "KRW", "IN_PROGRESS")))
                .thenReturn(Optional.empty());

        reservationExpiration.expireUnpaidReservations();
        assertThat(구매_요청_상태를_조회한다(id)).isEqualTo("ACCEPTED");
        reservationExpiration.expireUnpaidReservations();
        assertThat(구매_요청_상태를_조회한다(id)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("ON_SALE");
    }

    private long 새_구매_요청을_수락한다() throws Exception {
        mvc.perform(post("/api/products/1/purchase-requests").with(user("buyer")).with(csrf()))
                .andExpect(status().isOk());
        long id = jdbc.queryForObject("SELECT id FROM purchase_requests", Long.class);
        mvc.perform(post("/api/me/purchase-requests/{id}/accept", id).with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        return id;
    }

    private LocalDateTime 결제_기한을_조회한다(long id) {
        return jdbc.queryForObject("SELECT reservation_expires_at FROM purchase_requests WHERE id = ?", LocalDateTime.class, id);
    }

    private void 결제_기한을_과거로_설정한다(long id) {
        jdbc.update("UPDATE purchase_requests SET reservation_expires_at = ? WHERE id = ?",
                LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5), id);
    }

    private String 구매_요청_상태를_조회한다(long id) {
        return jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = ?", String.class, id);
    }

    @Test
    void 결제를_재시도해도_판매자_양도_알림과_결제사_승인은_한_번만_처리한다() throws Exception {
        String orderId = 결제를_준비한다();
        var confirmation = new TossCardPaymentClient.Confirmation("payment-key", orderId, 12000);
        when(toss.confirm(confirmation)).thenReturn(
                new TossCardPaymentClient.Approval("payment-key", orderId, 12000, "KRW", "DONE"));

        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("ACCEPTED");
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/me/purchase-requests/10/payment").with(user("buyer")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(결제_본문(orderId, 12000)))
                    .andExpect(status().isNoContent());
        }

        verify(toss).confirm(confirmation);
        var paidAt = jdbc.queryForObject("SELECT approved_at FROM purchase_payments WHERE request_id = 10",
                LocalDateTime.class);
        var dueAt = jdbc.queryForObject("SELECT transfer_due_at FROM purchase_requests WHERE id = 10",
                LocalDateTime.class);
        assertThat(dueAt).isBetween(paidAt.plusHours(24).minusSeconds(5), paidAt.plusHours(24));
        assertThat(jdbc.queryForList("SELECT member_id FROM notifications WHERE type = 'PURCHASE_PAID'", Long.class))
                .containsExactly(1L);
        verify(socketHandler).sendPurchaseNotification("seller", 10L);
        mvc.perform(get("/api/me/purchase-notifications").with(user("seller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("PURCHASE_PAID"));
        mvc.perform(get("/api/me/purchase-notifications").with(user("buyer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("PURCHASE_ACCEPTED"));
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT payment_key FROM purchase_payments WHERE request_id = 10", String.class))
                .isEqualTo("payment-key");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class))
                .isEqualTo("RESERVED");
    }

    @Test
    void 수동_양도_기한은_이용_시작을_넘지_않고_결제를_재시도해도_바뀌지_않는다() throws Exception {
        String orderId = 결제를_준비한다();
        LocalDateTime usageStart = LocalDateTime.now(ZoneOffset.UTC).plusHours(2).withNano(0);
        jdbc.update("UPDATE products SET usage_start_at = ? WHERE id = 1", usageStart);
        var confirmation = new TossCardPaymentClient.Confirmation("payment-key", orderId, 12000);
        when(toss.confirm(confirmation)).thenReturn(
                new TossCardPaymentClient.Approval("payment-key", orderId, 12000, "KRW", "DONE"));

        String url = "/api/me/purchase-requests/10/payment";
        mvc.perform(post(url).with(user("buyer")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(결제_본문(orderId, 12000)))
                .andExpect(status().isNoContent());
        String dueSql = "SELECT transfer_due_at FROM purchase_requests WHERE id = 10";
        assertThat(jdbc.queryForObject(dueSql, LocalDateTime.class)).isEqualTo(usageStart);

        jdbc.update("UPDATE products SET usage_start_at = ? WHERE id = 1", usageStart.plusHours(1));
        mvc.perform(post(url).with(user("buyer")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(결제_본문(orderId, 12000)))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject(dueSql, LocalDateTime.class)).isEqualTo(usageStart);

        String dueAt = usageStart.atOffset(ZoneOffset.UTC)
                .format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].transferDueAt").value(dueAt));
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].transferDueAt").value(dueAt));
    }

    @Test
    void 전달_기한이_임박한_거래는_반복_확인해도_판매자에게_한_번만_알린다() throws Exception {
        요청을_저장한다(10, 2);
        LocalDateTime due = LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30);
        jdbc.update("UPDATE purchase_requests SET status = 'PAID', transfer_due_at = ? WHERE id = 10", due);

        transactionTemplate.executeWithoutResult(transaction -> {
            transferReminder.notifySellers();
            verifyNoInteractions(socketHandler);
        });
        transferReminder.notifySellers();

        assertThat(jdbc.queryForList("""
                SELECT member_id FROM notifications WHERE type = 'PURCHASE_TRANSFER_DUE'
                """, Long.class)).containsExactly(1L);
        verify(socketHandler).sendPurchaseNotification("seller", 10L);
        mvc.perform(get("/api/me/purchase-notifications").with(user("seller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("PURCHASE_TRANSFER_DUE"));
    }

    @Test
    void 전달_기한이_없거나_범위_밖이거나_이미_양도했으면_알리지_않는다() {
        요청을_저장한다(10, 2);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        for (LocalDateTime due : java.util.Arrays.asList(null, now.minusMinutes(10), now.plusHours(2))) {
            jdbc.update("UPDATE purchase_requests SET status = 'PAID', transfer_due_at = ? WHERE id = 10", due);
            transferReminder.notifySellers();
        }
        jdbc.update("UPDATE purchase_requests SET status = 'TRANSFERRED', transfer_due_at = ? WHERE id = 10",
                now.plusMinutes(30));
        transferReminder.notifySellers();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isZero();
        verifyNoInteractions(socketHandler);
    }

    @Test
    void 기한을_넘긴_거래의_구매자만_취소를_요청하고_중복_요청은_한_번만_접수한다() throws Exception {
        요청을_저장한다(10, 2);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        jdbc.update("UPDATE purchase_requests SET status = 'PAID', transfer_due_at = ? WHERE id = 10", now.plusHours(1));
        String url = "/api/me/purchase-requests/10/cancel-request";

        mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isConflict());
        jdbc.update("UPDATE purchase_requests SET transfer_due_at = ? WHERE id = 10", now.minusMinutes(10));
        mvc.perform(post(url).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(url).with(user("seller")).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isNoContent());
        String timestamp = "SELECT cancellation_requested_at FROM purchase_requests WHERE id = 10";
        LocalDateTime firstRequest = jdbc.queryForObject(timestamp, LocalDateTime.class);
        assertThat(firstRequest).isNotNull();

        mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject(timestamp, LocalDateTime.class)).isEqualTo(firstRequest);
        mvc.perform(post("/api/me/purchase-requests/10/transfer").with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"transferDetails\":\"양도 안내\"}"))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForList("SELECT CONCAT(member_id, ':', type) FROM notifications", String.class))
                .containsExactly("1:PURCHASE_CANCEL_REQUESTED");
        verify(socketHandler).sendPurchaseNotification("seller", 10L);
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value("CANCEL_REQUESTED"));
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].status").value("CANCEL_REQUESTED"));
    }

    @Test
    void 취소_요청과_양도_등록이_동시에_들어오면_한_쪽만_성공한다() throws Exception {
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE purchase_requests SET status = 'PAID', transfer_due_at = ? WHERE id = 10",
                LocalDateTime.now(ZoneOffset.UTC).minusMinutes(10));
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        String url = "/api/me/purchase-requests/10";
        try {
            Future<Integer> cancel = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post(url + "/cancel-request").with(user("buyer")).with(csrf()))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> transfer = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post(url + "/transfer").with(user("seller")).with(csrf())
                                .contentType(MediaType.APPLICATION_JSON).content("{\"transferDetails\":\"양도 안내\"}"))
                        .andReturn().getResponse().getStatus();
            });
            int cancelStatus = cancel.get(10, TimeUnit.SECONDS);
            assertThat(new int[]{cancelStatus, transfer.get(10, TimeUnit.SECONDS)}).containsExactlyInAnyOrder(204, 409);
            boolean canceledFirst = cancelStatus == 204;
            assertThat(jdbc.queryForObject("SELECT cancellation_requested_at IS NOT NULL FROM purchase_requests WHERE id = 10",
                    Boolean.class)).isEqualTo(canceledFirst);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_transfers WHERE request_id = 10", Integer.class))
                    .isEqualTo(canceledFirst ? 0 : 1);
            assertThat(jdbc.queryForList("SELECT type FROM notifications", String.class))
                    .containsExactly(canceledFirst ? "PURCHASE_CANCEL_REQUESTED" : "PURCHASE_TRANSFERRED");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 전액_취소하면_상품을_다시_판매하고_양쪽에_한_번씩_알린다() throws Exception {
        String orderId = 취소_대기_결제를_저장한다();
        when(toss.cancel("cancel-test-key", orderId)).thenReturn(
                new TossCardPaymentClient.Cancellation("cancel-test-key", orderId, 12000, 0, "KRW", "CANCELED"));
        String url = "/api/me/purchase-requests/10/payment/cancel";
        mvc.perform(post(url).with(user("seller")).with(csrf())).andExpect(status().isNotFound());

        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> cancel = () -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post(url).with(user("buyer")).with(csrf())).andReturn().getResponse().getStatus();
            };
            Future<Integer> first = executor.submit(cancel);
            Future<Integer> second = executor.submit(cancel);
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(204);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(204);
        } finally {
            executor.shutdownNow();
        }
        mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isNoContent());
        verify(toss).cancel("cancel-test-key", orderId);
        assertThat(jdbc.queryForObject("SELECT version FROM products WHERE id = 1", Integer.class)).isEqualTo(1);
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value("CANCELED"))
                .andExpect(jsonPath("$[0].productStatus").value("ON_SALE"));
        mvc.perform(get("/api/products/1")).andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT CONCAT(member_id, ':', type) FROM notifications", String.class))
                .containsExactlyInAnyOrder("1:PURCHASE_SALE_CANCELED", "2:PURCHASE_CANCELED");
        mvc.perform(get("/api/me/purchase-notifications").with(user("seller")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("PURCHASE_SALE_CANCELED"));
        mvc.perform(get("/api/me/purchase-notifications").with(user("buyer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("PURCHASE_CANCELED"));
        verify(socketHandler).sendPurchaseNotification("seller", 10L);
        verify(socketHandler).sendPurchaseNotification("buyer", 10L);
    }

    @Test
    void 전액_취소가_확인됐을_때_판매_기한이_지났으면_상품을_판매_마감한다() throws Exception {
        String orderId = 취소_대기_결제를_저장한다();
        jdbc.update("UPDATE products SET sale_ends_at = ? WHERE id = 1",
                LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        when(toss.cancel("cancel-test-key", orderId)).thenReturn(
                new TossCardPaymentClient.Cancellation("cancel-test-key", orderId, 12000, 0, "KRW", "CANCELED"));

        mvc.perform(post("/api/me/purchase-requests/10/payment/cancel").with(user("buyer")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].status").value("CANCELED"))
                .andExpect(jsonPath("$[0].productStatus").value("EXPIRED"));
        mvc.perform(get("/api/products/1")).andExpect(status().isNotFound());
    }

    @Test
    void 취소_응답이_없거나_부분_취소이거나_주문이_다르면_취소_처리_중을_유지한다() throws Exception {
        String orderId = 취소_대기_결제를_저장한다();
        when(toss.cancel("cancel-test-key", orderId)).thenReturn(null,
                new TossCardPaymentClient.Cancellation("cancel-test-key", orderId, 12000, 1000, "KRW",
                        "PARTIAL_CANCELED"),
                new TossCardPaymentClient.Cancellation("cancel-test-key", "other-order", 12000, 0, "KRW",
                        "CANCELED"),
                new TossCardPaymentClient.Cancellation("cancel-test-key", orderId, 12000, 0, "KRW", "CANCELED"));

        String url = "/api/me/purchase-requests/10/payment/cancel";
        for (int attempt = 0; attempt < 3; attempt++) {
            mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isBadGateway());
            mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                    .andExpect(jsonPath("$[0].status").value("CANCEL_REQUESTED"))
                    .andExpect(jsonPath("$[0].productStatus").value("RESERVED"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isZero();
        }
        verifyNoInteractions(socketHandler);
        mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value("CANCELED"));
    }

    @Test
    void 취소를_접수하지_않으면_토스에_결제_취소를_보내지_않는다() throws Exception {
        취소_대기_결제를_저장한다();
        jdbc.update("UPDATE purchase_requests SET cancellation_requested_at = NULL WHERE id = 10");
        mvc.perform(post("/api/me/purchase-requests/10/payment/cancel").with(user("buyer")).with(csrf()))
                .andExpect(status().isConflict());
        verifyNoInteractions(toss);
    }

    private String 취소_대기_결제를_저장한다() {
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE products SET status = 'RESERVED' WHERE id = 1");
        jdbc.update("""
                UPDATE purchase_requests SET status = 'PAID', cancellation_requested_at = CURRENT_TIMESTAMP
                WHERE id = 10
                """);
        String orderId = "cancel-test-order";
        jdbc.update("""
                INSERT INTO purchase_payments (request_id, order_id, amount, payment_key, approved_at)
                VALUES (10, ?, 12000, 'cancel-test-key', CURRENT_TIMESTAMP)
                """, orderId);
        return orderId;
    }

    @Test
    void 결제_트랜잭션이_롤백되면_판매자_알림을_저장하거나_전송하지_않는다() throws Exception {
        String orderId = 결제를_준비한다();
        var confirmation = new TossCardPaymentClient.Confirmation("payment-key", orderId, 12000);
        when(toss.confirm(confirmation)).thenReturn(
                new TossCardPaymentClient.Approval("payment-key", orderId, 12000, "KRW", "DONE"));

        transactionTemplate.executeWithoutResult(transaction -> {
            purchasePaymentService.confirm(10, "buyer", confirmation);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'PURCHASE_PAID'",
                    Integer.class)).isEqualTo(1);
            verify(socketHandler, org.mockito.Mockito.never()).sendPurchaseNotification("seller", 10L);
            transaction.setRollbackOnly();
        });

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'PURCHASE_PAID'",
                Integer.class)).isZero();
        verify(socketHandler, org.mockito.Mockito.never()).sendPurchaseNotification("seller", 10L);
    }

    @Test
    void 주문_금액이나_구매자가_다르면_결제사에_승인을_요청하지_않는다() throws Exception {
        String orderId = 결제를_준비한다();
        String url = "/api/me/purchase-requests/10/payment";
        mvc.perform(post(url).with(user("buyer")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(결제_본문(orderId, 1)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(결제_본문(orderId, 12000)))
                .andExpect(status().isNotFound());
        verify(toss, org.mockito.Mockito.never()).confirm(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void 결제사_응답이_승인되지_않으면_결제_대기를_유지한다() throws Exception {
        String orderId = 결제를_준비한다();
        when(toss.confirm(new TossCardPaymentClient.Confirmation("payment-key", orderId, 12000)))
                .thenReturn(new TossCardPaymentClient.Approval("payment-key", orderId, 12000, "KRW", "ABORTED"));

        mvc.perform(post("/api/me/purchase-requests/10/payment").with(user("buyer")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(결제_본문(orderId, 12000)))
                .andExpect(status().isBadGateway());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForObject("SELECT payment_key FROM purchase_payments WHERE request_id = 10", String.class))
                .isNull();
    }

    @Test
    void 결제된_거래의_판매자가_등록하면_해당_구매자만_양도_정보를_조회한다() throws Exception {
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE purchase_requests SET status = 'PAID' WHERE id = 10");
        String url = "/api/me/purchase-requests/10/transfer";
        mvc.perform(post(url).with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transferDetails\":\"예약번호 ABC123\"}"))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("TRANSFERRED");
        mvc.perform(get(url).with(user("buyer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transferDetails").value("예약번호 ABC123"));
        mvc.perform(get(url).with(user("seller"))).andExpect(status().isNotFound());
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'other', 'unused', 'other@example.com', 'Other', CURRENT_TIMESTAMP)
                """);
        mvc.perform(get(url).with(user("other"))).andExpect(status().isNotFound());

        mvc.perform(post(url).with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transferDetails\":\"다른 예약번호\"}"))
                .andExpect(status().isConflict());
        mvc.perform(get(url).with(user("buyer")))
                .andExpect(jsonPath("$.transferDetails").value("예약번호 ABC123"));
        assertThat(jdbc.queryForList("SELECT member_id FROM notifications WHERE type = 'PURCHASE_TRANSFERRED'", Long.class))
                .containsExactly(2L);
        verify(socketHandler).sendPurchaseNotification("buyer", 10L);
        mvc.perform(get("/api/me/purchase-notifications").with(user("buyer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("PURCHASE_TRANSFERRED"));
    }

    @Test
    void 결제_대기_중이거나_판매자가_아니면_양도_정보를_등록할_수_없다() throws Exception {
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE purchase_requests SET status = 'ACCEPTED' WHERE id = 10");
        String url = "/api/me/purchase-requests/10/transfer";
        String body = "{\"transferDetails\":\"예약번호 ABC123\"}";
        mvc.perform(post(url).with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());

        jdbc.update("UPDATE purchase_requests SET status = 'PAID' WHERE id = 10");
        mvc.perform(post(url).with(user("buyer")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        mvc.perform(post(url).with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"transferDetails\":\"  \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(url).with(user("buyer"))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_transfers", Integer.class)).isZero();
    }

    @ParameterizedTest
    @CsvSource({"application/pdf, pdf", "image/jpeg, jpg", "image/png, png"})
    void 등록한_전자티켓은_결제_승인_후_해당_구매자만_원본을_다운로드한다(String mediaType, String extension)
            throws Exception {
        byte[] ticket = 예제_전자티켓(extension);
        mvc.perform(multipart("/api/products").file(전자티켓_상품())
                        .file(new MockMultipartFile("ticket", "original." + extension, mediaType, ticket))
                        .with(user("seller")).with(csrf()))
                .andExpect(status().isCreated());
        long productId = jdbc.queryForObject("SELECT id FROM products WHERE title = 'Electronic ticket'", Long.class);
        mvc.perform(get("/api/products/" + productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pdf").doesNotExist())
                .andExpect(jsonPath("$.deliveryMethod").value("ELECTRONIC_AUTO"));
        jdbc.update("""
                INSERT INTO purchase_requests
                    (id, product_id, buyer_id, seller_id, price_snapshot, status, created_at, updated_at)
                VALUES (10, ?, 2, 1, 12000, 'REQUESTED', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, productId);
        String url = "/api/me/purchase-requests/10";
        mvc.perform(post(url + "/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(url + "/ticket").with(user("buyer"))).andExpect(status().isNotFound());
        when(toss.testClientKey()).thenReturn("test_ck_example");
        mvc.perform(post(url + "/payment/prepare").with(user("buyer")).with(csrf()))
                .andExpect(status().isOk());
        String orderId = jdbc.queryForObject("SELECT order_id FROM purchase_payments WHERE request_id = 10", String.class);
        when(toss.confirm(new TossCardPaymentClient.Confirmation("payment-key", orderId, 12000)))
                .thenReturn(new TossCardPaymentClient.Approval("payment-key", orderId, 12000, "KRW", "DONE"));
        mvc.perform(post(url + "/payment").with(user("buyer")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(결제_본문(orderId, 12000)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value("TRANSFERRED"))
                .andExpect(jsonPath("$[0].electronicTicketAvailable").value(true));
        assertThat(jdbc.queryForObject("SELECT transfer_due_at FROM purchase_requests WHERE id = 10",
                LocalDateTime.class)).isNull();
        mvc.perform(get(url + "/ticket").with(user("buyer")))
                .andExpect(status().isOk())
                .andExpect(content().contentType(mediaType))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Content-Disposition", "attachment; filename=\"ticket." + extension + "\""))
                .andExpect(content().bytes(ticket));
        mvc.perform(get(url + "/ticket").with(user("seller"))).andExpect(status().isNotFound());
        mvc.perform(get(url + "/ticket")).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(member_id, ':', type) FROM notifications
                WHERE type IN ('PURCHASE_PAID', 'PURCHASE_TICKET_READY')
                """, String.class)).containsExactly("2:PURCHASE_TICKET_READY");
        verify(socketHandler, org.mockito.Mockito.times(2)).sendPurchaseNotification("buyer", 10L);
    }

    private byte[] 예제_전자티켓(String extension) throws java.io.IOException {
        if ("pdf".equals(extension)) {
            return "%PDF-1.7\nTest ticket".getBytes(StandardCharsets.US_ASCII);
        }
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), extension, output);
        return output.toByteArray();
    }

    @ParameterizedTest
    @CsvSource({"application/pdf, pdf", "image/jpeg, jpg", "image/png, png", "image/svg+xml, svg"})
    void 허용되지_않거나_형식과_다른_파일은_등록할_수_없다(String mediaType, String extension) throws Exception {
        mvc.perform(multipart("/api/products").file(전자티켓_상품())
                        .file(new MockMultipartFile("ticket", "fake." + extension, mediaType, new byte[]{1, 2, 3}))
                        .with(user("seller")).with(csrf()))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE title = 'Electronic ticket'", Integer.class))
                .isZero();
    }

    @Test
    void 예약_중에는_대기_요청을_유지하고_판매_완료_뒤에는_다른_요청을_종료한다() throws Exception {
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'waiting-buyer', 'unused', 'waiting@example.com', 'Waiting', CURRENT_TIMESTAMP),
                       (4, 'rejected-buyer', 'unused', 'rejected@example.com', 'Rejected', CURRENT_TIMESTAMP),
                       (5, 'withdrawn-buyer', 'unused', 'withdrawn@example.com', 'Withdrawn', CURRENT_TIMESTAMP)
                """);
        요청을_저장한다(10, 2);
        요청을_저장한다(11, 3);
        요청을_저장한다(12, 4);
        요청을_저장한다(13, 5);
        jdbc.update("UPDATE purchase_requests SET status = 'REJECTED' WHERE id = 12");
        jdbc.update("UPDATE purchase_requests SET status = 'CANCELED' WHERE id = 13");
        jdbc.update("""
                INSERT INTO products (id, title, type, price, usage_start_at, usage_end_at, capacity,
                                      status, sale_ends_at, created_at, seller_id)
                SELECT 2, 'Another stay', type, price, usage_start_at, usage_end_at, capacity,
                       status, sale_ends_at, created_at, seller_id
                FROM products WHERE id = 1
                """);
        mvc.perform(post("/api/products/2/purchase-requests").with(user("waiting-buyer")).with(csrf()))
                .andExpect(status().isOk());

        mvc.perform(post("/api/me/purchase-requests/10/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(구매_요청_상태를_조회한다(11)).isEqualTo("REQUESTED");
        jdbc.update("UPDATE purchase_requests SET status = 'TRANSFERRED' WHERE id = 10");
        assertThat(구매_요청_상태를_조회한다(11)).isEqualTo("REQUESTED");

        String confirmReceipt = "/api/me/purchase-requests/10/confirm-receipt";
        mvc.perform(post(confirmReceipt).with(user("buyer")).with(csrf())).andExpect(status().isNoContent());

        assertThat(구매_요청_상태를_조회한다(10)).isEqualTo("COMPLETED");
        assertThat(구매_요청_상태를_조회한다(11)).isEqualTo("SOLD_TO_OTHER");
        assertThat(구매_요청_상태를_조회한다(12)).isEqualTo("REJECTED");
        assertThat(구매_요청_상태를_조회한다(13)).isEqualTo("CANCELED");
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE product_id = 2", String.class))
                .isEqualTo("REQUESTED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("SOLD");

        mvc.perform(get("/api/me/purchase-requests/sent").with(user("waiting-buyer")))
                .andExpect(jsonPath("$[?(@.id == 11)].status", containsInAnyOrder("SOLD_TO_OTHER")));
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[?(@.id == 11)].status", containsInAnyOrder("SOLD_TO_OTHER")));
        mvc.perform(post("/api/me/purchase-requests/11/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/me/purchase-requests/11/withdraw").with(user("waiting-buyer")).with(csrf()))
                .andExpect(status().isConflict());

        LocalDateTime closedAt = jdbc.queryForObject("SELECT updated_at FROM purchase_requests WHERE id = 11",
                LocalDateTime.class);
        mvc.perform(post(confirmReceipt).with(user("buyer")).with(csrf())).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT updated_at FROM purchase_requests WHERE id = 11", LocalDateTime.class))
                .isEqualTo(closedAt);
    }

    @Test
    void 완료_거래의_문제를_접수하면_구매자와_판매자가_접수_상태를_본다() throws Exception {
        완료된_구매_거래를_저장한다();

        mvc.perform(문제_신고_요청("buyer", "INVALID_RESERVATION", "  예약을 확인할 수 없어요.  "))
                .andExpect(status().isNoContent());
        mvc.perform(문제_신고_요청("buyer", "OTHER", "다시 보낸 설명"))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT reason FROM purchase_issue_reports WHERE request_id = 10", String.class))
                .isEqualTo("INVALID_RESERVATION");
        assertThat(jdbc.queryForObject("SELECT description FROM purchase_issue_reports WHERE request_id = 10", String.class))
                .isEqualTo("예약을 확인할 수 없어요.");
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$[0].issueStatus").value("SUBMITTED"))
                .andExpect(jsonPath("$[0].description").doesNotExist());
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$[0].issueStatus").value("SUBMITTED"))
                .andExpect(jsonPath("$[0].description").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("SOLD");
        verifyNoInteractions(toss);
    }

    @Test
    void 거래의_구매자만_문제를_신고할_수_있다() throws Exception {
        완료된_구매_거래를_저장한다();
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'other', 'unused', 'other@example.com', 'Other', CURRENT_TIMESTAMP)
                """);

        mvc.perform(post("/api/me/purchase-requests/10/issue-report").with(csrf()))
                .andExpect(status().isUnauthorized());
        mvc.perform(문제_신고_요청("seller", "ALREADY_USED", "이미 사용됐어요."))
                .andExpect(status().isNotFound());
        mvc.perform(문제_신고_요청("other", "ALREADY_USED", "이미 사용됐어요."))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_issue_reports", Integer.class)).isZero();
    }

    @Test
    void 양도_전_거래나_사유와_설명이_유효하지_않은_신고는_접수하지_않는다() throws Exception {
        요청을_저장한다(10, 2);
        mvc.perform(문제_신고_요청("buyer", "OTHER", "이용 문제"))
                .andExpect(status().isConflict());
        jdbc.update("UPDATE purchase_requests SET status = 'COMPLETED' WHERE id = 10");

        mvc.perform(문제_신고_요청("buyer", "UNKNOWN", "이용 문제")).andExpect(status().isBadRequest());
        mvc.perform(문제_신고_요청("buyer", "OTHER", "   ")).andExpect(status().isBadRequest());
        mvc.perform(문제_신고_요청("buyer", "OTHER", "가".repeat(1001))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_issue_reports", Integer.class)).isZero();
    }

    @Test
    void 같은_완료_거래에_동시에_신고해도_한_건만_접수한다() throws Exception {
        완료된_구매_거래를_저장한다();
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> report = () -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(문제_신고_요청("buyer", "DIFFERENT_TERMS", "예약 내용이 달라요."))
                        .andReturn().getResponse().getStatus();
            };
            Future<Integer> first = executor.submit(report);
            Future<Integer> second = executor.submit(report);
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(204);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(204);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_issue_reports", Integer.class)).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 활성_운영자만_신고를_조회하거나_처리할_수_있다() throws Exception {
        운영_테스트용_신고를_접수한다();
        String url = "/api/admin/purchase-issues";

        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url + "/access")).andExpect(status().isUnauthorized());
        mvc.perform(patch(url + "/10/status").with(csrf())).andExpect(status().isUnauthorized());
        for (String loginId : new String[]{"buyer", "seller", "inactive-operator"}) {
            mvc.perform(get(url + "/access").with(user(loginId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.canManageIssues").value(false));
            mvc.perform(get(url).with(user(loginId).roles("ADMIN"))).andExpect(status().isForbidden());
            mvc.perform(신고_상태_변경_요청(10, "SUBMITTED", "IN_REVIEW").with(user(loginId)))
                    .andExpect(status().isForbidden());
            mvc.perform(신고_결정_요청(10, "SUBMITTED", "REFUND_APPROVED", "구매 문제 확인").with(user(loginId)))
                    .andExpect(status().isForbidden());
            mvc.perform(post(url + "/10/refund").with(user(loginId)).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        MockHttpSession operator = 운영자로_로그인한다();
        mvc.perform(get(url + "/access").session(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canManageIssues").value(true));
        mvc.perform(get(url).session(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues[0].requestId").value("10"))
                .andExpect(jsonPath("$.issues[0].productTitle").value("Test stay"))
                .andExpect(jsonPath("$.issues[0].reason").value("INVALID_RESERVATION"))
                .andExpect(jsonPath("$.issues[0].description").value("예약을 확인할 수 없어요."))
                .andExpect(jsonPath("$.issues[0].status").value("SUBMITTED"))
                .andExpect(jsonPath("$.issues[0].createdAt").isString())
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void 운영자_권한을_회수하면_기존_세션도_신고에_접근할_수_없다() throws Exception {
        운영_테스트용_신고를_접수한다();
        MockHttpSession operator = 운영자로_로그인한다();
        String url = "/api/admin/purchase-issues";
        mvc.perform(get(url).session(operator)).andExpect(status().isOk());

        jdbc.update("UPDATE members SET member_role = 'USER' WHERE login_id = 'operator'");

        mvc.perform(get(url + "/access").session(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canManageIssues").value(false));
        mvc.perform(get(url).session(operator)).andExpect(status().isForbidden());
        mvc.perform(신고_상태_변경_요청(10, "SUBMITTED", "IN_REVIEW").session(operator))
                .andExpect(status().isForbidden());
    }

    @Test
    void 운영자가_바꾼_신고_상태를_구매자와_판매자가_확인할_수_있다() throws Exception {
        운영_테스트용_신고를_접수한다();
        MockHttpSession operator = 운영자로_로그인한다();
        mvc.perform(신고_상태_변경_요청(10, "SUBMITTED", "IN_REVIEW").session(operator))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$[0].issueStatus").value("IN_REVIEW"))
                .andExpect(jsonPath("$[0].issueDecisionReason").doesNotExist());
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$[0].issueStatus").value("IN_REVIEW"))
                .andExpect(jsonPath("$[0].issueDecisionReason").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("SOLD");
        verifyNoInteractions(toss);
    }

    @Test
    void 신고_상태를_중복_저장해도_되고_오래된_상태로_새_변경을_덮어쓸_수_없다() throws Exception {
        운영_테스트용_신고를_접수한다();
        MockHttpSession operator = 운영자로_로그인한다();
        var update = 신고_상태_변경_요청(10, "SUBMITTED", "IN_REVIEW").session(operator);
        mvc.perform(update).andExpect(status().isNoContent());
        mvc.perform(update).andExpect(status().isNoContent());
        mvc.perform(신고_결정_요청(10, "SUBMITTED", "REFUND_APPROVED", "다른 운영자의 결정").session(operator))
                .andExpect(status().isConflict());
        mvc.perform(신고_상태_변경_요청(10, "IN_REVIEW", "UNKNOWN").session(operator))
                .andExpect(status().isBadRequest());
        mvc.perform(신고_상태_변경_요청(99, "SUBMITTED", "IN_REVIEW").session(operator))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_issue_reports WHERE request_id = 10", String.class))
                .isEqualTo("IN_REVIEW");
    }

    @ParameterizedTest
    @CsvSource({"SUBMITTED, REFUND_APPROVED", "IN_REVIEW, REJECTED", "RESOLVED, REFUND_APPROVED"})
    void 운영자_기각과_환불_완료는_양쪽에_결과를_표시하고_한_번만_알린다(String previousStatus, String result) throws Exception {
        운영_테스트용_신고를_접수한다();
        MockHttpSession operator = 운영자로_로그인한다();
        if ("IN_REVIEW".equals(previousStatus)) {
            mvc.perform(신고_상태_변경_요청(10, "SUBMITTED", "IN_REVIEW").session(operator))
                    .andExpect(status().isNoContent());
        } else if ("RESOLVED".equals(previousStatus)) {
            jdbc.update("UPDATE purchase_issue_reports SET status = 'RESOLVED' WHERE request_id = 10");
            mvc.perform(get("/api/admin/purchase-issues").session(operator))
                    .andExpect(jsonPath("$.issues[0].status").value("RESOLVED"))
                    .andExpect(jsonPath("$.issues[0].decisionReason").doesNotExist());
        }
        신고_거래의_승인된_결제를_저장한다();
        boolean refundApproved = "REFUND_APPROVED".equals(result);
        if (refundApproved) {
            when(toss.cancelForReportedPurchase("issue-payment", "issue-order")).thenReturn(신고_전액_취소_응답());
        }
        String issueStatus = refundApproved ? "REFUNDED" : result;
        String tradeStatus = refundApproved ? "CANCELED" : "COMPLETED";

        String reason = "예약 내역을 확인해 판단했어요.";
        mvc.perform(신고_결정_요청(10, previousStatus, result, "  " + reason + "  ").session(operator))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/purchase-issues").session(operator))
                .andExpect(jsonPath("$.issues[0].status").value(issueStatus))
                .andExpect(jsonPath("$.issues[0].decisionReason").value(reason));
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value(tradeStatus))
                .andExpect(jsonPath("$[0].issueStatus").value(issueStatus))
                .andExpect(jsonPath("$[0].issueDecisionReason").value(reason))
                .andExpect(jsonPath("$[0].description").doesNotExist())
                .andExpect(jsonPath("$[0].reason").doesNotExist());
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].status").value(tradeStatus))
                .andExpect(jsonPath("$[0].issueStatus").value(issueStatus))
                .andExpect(jsonPath("$[0].issueDecisionReason").value(reason))
                .andExpect(jsonPath("$[0].description").doesNotExist())
                .andExpect(jsonPath("$[0].reason").doesNotExist());
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("seller")))
                .andExpect(jsonPath("$").isEmpty());
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("SOLD");
        assertThat(jdbc.queryForObject("SELECT payment_key FROM purchase_payments WHERE request_id = 10", String.class))
                .isEqualTo("issue-payment");
        if (refundApproved) {
            verify(toss).cancelForReportedPurchase("issue-payment", "issue-order");
        } else {
            verifyNoInteractions(toss);
        }
        String outcome = refundApproved ? "REFUNDED" : "REJECTED";
        String buyerType = "PURCHASE_ISSUE_" + outcome;
        String sellerType = "PURCHASE_SALE_ISSUE_" + outcome;
        mvc.perform(신고_결정_요청(10, previousStatus, result, reason).session(operator))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForList("SELECT CONCAT(member_id, ':', type) FROM notifications", String.class))
                .containsExactlyInAnyOrder("1:" + sellerType, "2:" + buyerType);
        mvc.perform(get("/api/me/purchase-notifications").with(user("buyer")))
                .andExpect(jsonPath("$[0].type").value(buyerType));
        mvc.perform(get("/api/me/purchase-notifications").with(user("seller")))
                .andExpect(jsonPath("$[0].type").value(sellerType));
        verify(socketHandler).sendPurchaseNotification("buyer", 10L);
        verify(socketHandler).sendPurchaseNotification("seller", 10L);
    }

    @Test
    void 승인이나_기각에는_유효한_처리_사유가_필요하다() throws Exception {
        운영_테스트용_신고를_접수한다();
        MockHttpSession operator = 운영자로_로그인한다();

        for (String result : new String[]{"REFUND_APPROVED", "REJECTED"}) {
            mvc.perform(신고_상태_변경_요청(10, "SUBMITTED", result).session(operator))
                    .andExpect(status().isBadRequest());
            mvc.perform(신고_결정_요청(10, "SUBMITTED", result, "   ").session(operator))
                    .andExpect(status().isBadRequest());
            mvc.perform(신고_결정_요청(10, "SUBMITTED", result, "가".repeat(501)).session(operator))
                    .andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_issue_reports WHERE request_id = 10", String.class))
                .isEqualTo("SUBMITTED");
    }

    @Test
    void 같은_결정은_재시도할_수_있고_확정된_결과나_사유는_덮어쓸_수_없다() throws Exception {
        운영_테스트용_신고를_접수한다();
        MockHttpSession operator = 운영자로_로그인한다();
        신고_거래의_승인된_결제를_저장한다();
        when(toss.cancelForReportedPurchase("issue-payment", "issue-order")).thenReturn(신고_전액_취소_응답());
        String reason = "사용을 확인할 수 없어요.";
        mvc.perform(신고_결정_요청(10, "SUBMITTED", "REFUND_APPROVED", reason).session(operator))
                .andExpect(status().isNoContent());
        mvc.perform(신고_결정_요청(10, "SUBMITTED", "REFUND_APPROVED", reason).session(operator))
                .andExpect(status().isNoContent());
        mvc.perform(신고_결정_요청(10, "SUBMITTED", "REFUND_APPROVED", "다른 처리 사유").session(operator))
                .andExpect(status().isConflict());
        mvc.perform(신고_결정_요청(10, "REFUNDED", "REJECTED", "결과 변경").session(operator))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT decision_reason FROM purchase_issue_reports WHERE request_id = 10",
                String.class)).isEqualTo(reason);
        verify(toss).cancelForReportedPurchase("issue-payment", "issue-order");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({"issue-payment, issue-order, 12000, 1000, KRW, PARTIAL_CANCELED",
                "issue-payment, other-order, 12000, 0, KRW, CANCELED",
                "issue-payment, issue-order, 12000, 1000, KRW, CANCELED"})
    void 토스_응답이_해당_주문의_전액_취소와_일치할_때만_환불을_완료한다(
            String paymentKey, String orderId, int total, int balance, String currency, String statusValue) throws Exception {
        운영_테스트용_신고를_접수한다();
        신고_거래의_승인된_결제를_저장한다();
        MockHttpSession operator = 운영자로_로그인한다();
        when(toss.cancelForReportedPurchase("issue-payment", "issue-order")).thenReturn(
                new TossCardPaymentClient.Cancellation(paymentKey, orderId, total, balance, currency, statusValue),
                신고_전액_취소_응답());

        mvc.perform(신고_결정_요청(10, "SUBMITTED", "REFUND_APPROVED", "예약이 무효예요.").session(operator))
                .andExpect(status().isAccepted());
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$[0].issueStatus").value("REFUND_APPROVED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isZero();

        verifyNoInteractions(socketHandler);

        var retry = post("/api/admin/purchase-issues/10/refund").session(operator).with(csrf());
        mvc.perform(retry).andExpect(status().isNoContent());
        mvc.perform(retry).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_issue_reports WHERE request_id = 10", String.class))
                .isEqualTo("REFUNDED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isEqualTo(2);
        verify(socketHandler).sendPurchaseNotification("buyer", 10L);
        verify(socketHandler).sendPurchaseNotification("seller", 10L);
        verify(toss, times(2)).cancelForReportedPurchase("issue-payment", "issue-order");
    }

    @Test
    void 기존_신고의_환불_재시도에서_토스_결과가_불명확하면_승인_상태를_보존한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        신고_거래의_승인된_결제를_저장한다();
        jdbc.update("UPDATE purchase_issue_reports SET status = 'REFUND_APPROVED', decision_reason = ? WHERE request_id = 10",
                "이전에 승인한 사유");
        MockHttpSession operator = 운영자로_로그인한다();
        when(toss.cancelForReportedPurchase("issue-payment", "issue-order"))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY))
                .thenReturn(신고_전액_취소_응답());

        var retry = post("/api/admin/purchase-issues/10/refund").session(operator).with(csrf());
        mvc.perform(retry).andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_issue_reports WHERE request_id = 10", String.class))
                .isEqualTo("REFUND_APPROVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isZero();

        mvc.perform(retry).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT decision_reason FROM purchase_issue_reports WHERE request_id = 10", String.class))
                .isEqualTo("이전에 승인한 사유");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isEqualTo(2);
    }

    @Test
    void 승인된_신고에_토스_결제가_없으면_환불을_완료하거나_알리지_않는다() throws Exception {
        운영_테스트용_신고를_접수한다();
        MockHttpSession operator = 운영자로_로그인한다();

        var retry = post("/api/admin/purchase-issues/10/refund").session(operator).with(csrf());
        mvc.perform(retry).andExpect(status().isConflict());
        mvc.perform(신고_결정_요청(10, "SUBMITTED", "REFUND_APPROVED", "예약이 무효예요.").session(operator))
                .andExpect(status().is(422));
        mvc.perform(retry).andExpect(status().is(422));
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_issue_reports WHERE request_id = 10", String.class))
                .isEqualTo("REFUND_APPROVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isZero();
        verifyNoInteractions(toss);
    }

    @Test
    void 인수_전_신고가_처리_중이면_인수_확인을_막고_기각되면_다시_허용한다() throws Exception {
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE products SET status = 'RESERVED' WHERE id = 1");
        jdbc.update("UPDATE purchase_requests SET status = 'TRANSFERRED' WHERE id = 10");
        mvc.perform(문제_신고_요청("buyer", "OTHER", "티켓에 문제가 있어요.")).andExpect(status().isNoContent());
        mvc.perform(문제_신고_요청("buyer", "ALREADY_USED", "다시 보낸 신고")).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_issue_reports", Integer.class)).isEqualTo(1);

        var receipt = post("/api/me/purchase-requests/10/confirm-receipt").with(user("buyer")).with(csrf());
        for (String issueStatus : List.of("SUBMITTED", "IN_REVIEW", "REFUND_APPROVED")) {
            jdbc.update("UPDATE purchase_issue_reports SET status = ? WHERE request_id = 10", issueStatus);
            mvc.perform(receipt).andExpect(status().isConflict());
        }
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("TRANSFERRED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class))
                .isEqualTo("RESERVED");

        jdbc.update("UPDATE purchase_issue_reports SET status = 'REJECTED' WHERE request_id = 10");
        mvc.perform(receipt).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("COMPLETED");
    }

    @Test
    void 운영자가_인수_전_신고의_환불을_승인하면_토스_취소_확인_후_거래를_취소한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        jdbc.update("DELETE FROM purchase_issue_reports WHERE request_id = 10");
        jdbc.update("UPDATE products SET status = 'RESERVED' WHERE id = 1");
        jdbc.update("UPDATE purchase_requests SET status = 'TRANSFERRED' WHERE id = 10");
        mvc.perform(문제_신고_요청("buyer", "ALREADY_USED", "이미 사용됐어요.")).andExpect(status().isNoContent());
        신고_거래의_승인된_결제를_저장한다();
        when(toss.cancelForReportedPurchase("issue-payment", "issue-order")).thenReturn(신고_전액_취소_응답());

        mvc.perform(신고_결정_요청(10, "SUBMITTED", "REFUND_APPROVED", "사용된 티켓으로 확인")
                        .session(운영자로_로그인한다()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].status").value("CANCELED"))
                .andExpect(jsonPath("$[0].issueStatus").value("REFUNDED"));
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class))
                .isEqualTo("STOPPED");
    }

    @Test
    void 해당_판매자가_소명을_재시도해도_활성_운영자에게만_한_번_알린다() throws Exception {
        운영_테스트용_신고를_접수한다();
        String url = "/api/me/purchase-requests/10/issue-report/seller-response";
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].sellerResponseSubmitted").value(false))
                .andExpect(jsonPath("$[0].issueReason").value("INVALID_RESERVATION"))
                .andExpect(jsonPath("$[0].issueDescription").value("예약을 확인할 수 없어요."));
        mvc.perform(post(url).with(user("buyer")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"description":"구매자의 입력"}
                                """))
                .andExpect(status().isNotFound());
        mvc.perform(post(url).with(user("seller")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"description":"  발급처에서 유효한 티켓으로 확인했어요.  "}
                                """))
                .andExpect(status().isNoContent());
        mvc.perform(post(url).with(user("seller")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"description":"두 번째 소명"}
                                """))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].sellerResponseSubmitted").value(true))
                .andExpect(jsonPath("$[0].sellerResponse").doesNotExist());
        mvc.perform(get("/api/admin/purchase-issues").session(운영자로_로그인한다()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues[0].description").value("예약을 확인할 수 없어요."))
                .andExpect(jsonPath("$.issues[0].sellerResponse").value("발급처에서 유효한 티켓으로 확인했어요."));
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].sellerResponse").doesNotExist());
        assertThat(jdbc.queryForList("SELECT CONCAT(member_id, ':', type) FROM notifications", String.class))
                .containsExactly("3:PURCHASE_ISSUE_RESPONSE");
        mvc.perform(get("/api/me/purchase-notifications").session(운영자로_로그인한다()))
                .andExpect(jsonPath("$[0].type").value("PURCHASE_ISSUE_RESPONSE"));
        verify(socketHandler).sendPurchaseNotification("operator", 10L);
        verifyNoMoreInteractions(socketHandler);
    }

    @Test
    void 구매자가_신고를_재전송해도_해당_판매자에게만_한_번_알린다() throws Exception {
        완료된_구매_거래를_저장한다();
        var request = 문제_신고_요청("buyer", "INVALID_RESERVATION", "예약 확인이 필요해요.");
        mvc.perform(request).andExpect(status().isNoContent());
        mvc.perform(request).andExpect(status().isNoContent());

        assertThat(jdbc.queryForList("SELECT CONCAT(member_id, ':', type) FROM notifications", String.class))
                .containsExactly("1:PURCHASE_ISSUE_SUBMITTED");
        mvc.perform(get("/api/me/purchase-notifications").with(user("seller")))
                .andExpect(jsonPath("$[0].type").value("PURCHASE_ISSUE_SUBMITTED"));
        verify(socketHandler).sendPurchaseNotification("seller", 10L);
        verifyNoMoreInteractions(socketHandler);
    }

    @Test
    void 기각된_신고에는_판매자가_새_소명을_제출할_수_없다() throws Exception {
        운영_테스트용_신고를_접수한다();
        jdbc.update("UPDATE purchase_issue_reports SET status = 'REJECTED' WHERE request_id = 10");

        mvc.perform(post("/api/me/purchase-requests/10/issue-report/seller-response").with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"description":"처리가 끝난 뒤에 작성한 소명"}
                                """))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT seller_response FROM purchase_issue_reports WHERE request_id = 10",
                String.class)).isNull();
    }

    private void 신고_거래의_승인된_결제를_저장한다() {
        jdbc.update("""
                INSERT INTO purchase_payments (request_id, order_id, amount, payment_key, approved_at)
                VALUES (10, 'issue-order', 12000, 'issue-payment', CURRENT_TIMESTAMP)
                """);
    }

    private TossCardPaymentClient.Cancellation 신고_전액_취소_응답() {
        return new TossCardPaymentClient.Cancellation("issue-payment", "issue-order", 12000, 0, "KRW", "CANCELED");
    }

    @Test
    void 신고에_증빙_여러_장을_한_번만_저장하고_해당_판매자와_운영자만_조회한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        jdbc.update("DELETE FROM purchase_issue_reports");
        byte[] png = 예제_전자티켓("png");
        byte[] jpg = 예제_전자티켓("jpg");
        var pngFile = new MockMultipartFile("images", "evidence.png", "image/png", png);
        var jpgFile = new MockMultipartFile("images", "evidence.jpg", "image/jpeg", jpg);
        mvc.perform(증빙_첨부_신고(pngFile, jpgFile)).andExpect(status().isNoContent());
        mvc.perform(증빙_첨부_신고(pngFile, jpgFile)).andExpect(status().isNoContent());

        var ids = jdbc.queryForList("SELECT id FROM purchase_issue_evidence ORDER BY id", Long.class);
        assertThat(ids).hasSize(2);
        String sellerUrl = "/api/me/purchase-requests/10/issue-report/evidence";
        String adminUrl = "/api/admin/purchase-issues/10/evidence";
        var operator = 운영자로_로그인한다();
        mvc.perform(get(sellerUrl).with(user("seller")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get(adminUrl).session(operator))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get(sellerUrl + "/" + ids.get(0)).with(user("seller")))
                .andExpect(status().isOk()).andExpect(content().bytes(png));
        mvc.perform(get(adminUrl + "/" + ids.get(1)).session(operator))
                .andExpect(status().isOk()).andExpect(content().bytes(jpg));
        mvc.perform(get(sellerUrl + "/" + ids.get(0)).with(user("buyer")))
                .andExpect(status().isNotFound());
        mvc.perform(get(adminUrl + "/" + ids.get(1)).with(user("seller")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/purchase-issues/11/evidence/" + ids.get(0)).session(operator))
                .andExpect(status().isNotFound());
    }

    @Test
    void 잘못된_증빙이나_첨부_개수_초과가_있으면_신고도_저장하지_않는다() throws Exception {
        완료된_구매_거래를_저장한다();
        var valid = new MockMultipartFile("images", "valid.png", "image/png", 예제_전자티켓("png"));
        var invalid = new MockMultipartFile("images", "fake.png", "image/png", new byte[]{1});
        mvc.perform(증빙_첨부_신고(valid, invalid)).andExpect(status().isBadRequest());
        mvc.perform(증빙_첨부_신고(valid, valid, valid, valid, valid, valid))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_issue_reports", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_issue_evidence", Integer.class)).isZero();
    }

    private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder 증빙_첨부_신고(MockMultipartFile... images) {
        var request = multipart("/api/me/purchase-requests/10/issue-report")
                .file(new MockMultipartFile("report", "", "application/json", """
                        {"reason":"INVALID_RESERVATION","description":"예약 확인이 되지 않아요."}
                        """.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        for (var image : images) {
            request.file(image);
        }
        return request.with(user("buyer")).with(csrf());
    }

    @ParameterizedTest
    @CsvSource({
            "ALL,6", "SUBMITTED,1", "IN_REVIEW,1", "REFUND_APPROVED,1", "COMPLETED,3"
    })
    void 운영자는_상태별_탭에서_해당하는_신고만_조회한다(String filter, int count) throws Exception {
        운영_테스트용_신고를_접수한다();
        String[] statuses = {"SUBMITTED", "IN_REVIEW", "REFUND_APPROVED", "REFUNDED", "REJECTED", "RESOLVED"};
        jdbc.update("DELETE FROM purchase_issue_reports");
        for (int index = 0; index < statuses.length; index++) {
            상태별_조회용_신고를_저장한다(100 + index, statuses[index]);
        }
        var result = mvc.perform(get("/api/admin/purchase-issues")
                        .param("filter", filter).session(운영자로_로그인한다()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues.length()").value(count))
                .andExpect(jsonPath("$.hasNext").value(false));
        if ("COMPLETED".equals(filter)) {
            result.andExpect(jsonPath("$.issues[*].status",
                    containsInAnyOrder("REFUNDED", "REJECTED", "RESOLVED")));
        } else if (!"ALL".equals(filter)) {
            result.andExpect(jsonPath("$.issues[0].status").value(filter));
        }
    }

    @Test
    void 상태별_필터를_먼저_적용한_뒤_신고_목록을_페이지로_나눈다() throws Exception {
        운영_테스트용_신고를_접수한다();
        for (int index = 0; index < 21; index++) {
            상태별_조회용_신고를_저장한다(100 + index, "IN_REVIEW");
            상태별_조회용_신고를_저장한다(200 + index, "SUBMITTED");
        }
        var operator = 운영자로_로그인한다();
        mvc.perform(get("/api/admin/purchase-issues").param("filter", "IN_REVIEW").session(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues.length()").value(20))
                .andExpect(jsonPath("$.issues[0].requestId").value("120"))
                .andExpect(jsonPath("$.issues[19].requestId").value("101"))
                .andExpect(jsonPath("$.hasNext").value(true));
        mvc.perform(get("/api/admin/purchase-issues").param("filter", "IN_REVIEW")
                        .param("page", "1").session(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues.length()").value(1))
                .andExpect(jsonPath("$.issues[0].requestId").value("100"))
                .andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(get("/api/admin/purchase-issues").param("filter", "IN_REVIEW")
                        .param("query", "100").param("reason", "INVALID_RESERVATION").session(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues.length()").value(1))
                .andExpect(jsonPath("$.issues[0].requestId").value("100"))
                .andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(get("/api/admin/purchase-issues").param("filter", "IN_REVIEW")
                        .param("page", "2").session(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues").isEmpty())
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void 잘못된_신고_필터와_음수_페이지는_거절하고_운영자_권한을_확인한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        var operator = 운영자로_로그인한다();
        mvc.perform(get("/api/admin/purchase-issues").param("filter", "UNKNOWN").session(operator))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/purchase-issues").param("page", "-1").session(operator))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/purchase-issues").param("filter", "COMPLETED").with(user("buyer")))
                .andExpect(status().isForbidden());
    }

    private void 상태별_조회용_신고를_저장한다(int requestId, String reportStatus) {
        요청을_저장한다(requestId, 2);
        jdbc.update("UPDATE purchase_requests SET status = 'COMPLETED' WHERE id = ?", requestId);
        jdbc.update("""
                INSERT INTO purchase_issue_reports (request_id, reason, description, status, created_at)
                VALUES (?, 'INVALID_RESERVATION', '신고 내용', ?, '2026-12-01 00:00:00')
                """, requestId, reportStatus);
    }

    @ParameterizedTest
    @CsvSource({"stay,1", "10,1", "100,0", "%,0", "_,0", "없는매물,0"})
    void 운영자는_매물명_부분검색과_거래번호_정확검색을_할_수_있다(String query, int count) throws Exception {
        운영_테스트용_신고를_접수한다();
        mvc.perform(get("/api/admin/purchase-issues").param("query", query).session(운영자로_로그인한다()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues.length()").value(count));
    }

    @Test
    void 검색과_신고사유와_상태_필터를_함께_적용하고_특수문자를_그대로_찾는다() throws Exception {
        운영_테스트용_신고를_접수한다();
        jdbc.update("UPDATE products SET title = 'Test 10%_! stay' WHERE id = 1");
        var operator = 운영자로_로그인한다();
        mvc.perform(get("/api/admin/purchase-issues").param("query", "%_!").param("filter", "SUBMITTED")
                        .param("reason", "INVALID_RESERVATION").session(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issues[0].requestId").value("10"));
        mvc.perform(get("/api/admin/purchase-issues").param("query", "stay").param("filter", "IN_REVIEW")
                        .param("reason", "INVALID_RESERVATION").session(operator))
                .andExpect(jsonPath("$.issues").isEmpty());
        mvc.perform(get("/api/admin/purchase-issues").param("query", "stay")
                        .param("reason", "ALREADY_USED").session(operator))
                .andExpect(jsonPath("$.issues").isEmpty());
        mvc.perform(get("/api/admin/purchase-issues").param("reason", "UNKNOWN").session(operator))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/purchase-issues").param("query", "a".repeat(101)).session(operator))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 운영자만_신고의_거래당사자_결제금액_거래시각과_이력을_조회한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        신고_거래의_승인된_결제를_저장한다();
        jdbc.update("""
                UPDATE purchase_requests
                SET transferred_at = TIMESTAMP '2026-12-01 01:00:00',
                    completed_at = TIMESTAMP '2026-12-01 02:00:00' WHERE id = 10
                """);
        var operator = 운영자로_로그인한다();
        mvc.perform(get("/api/admin/purchase-issues/10").session(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trade.buyerId").value("2"))
                .andExpect(jsonPath("$.trade.buyerNickname").value("Buyer"))
                .andExpect(jsonPath("$.trade.sellerId").value("1"))
                .andExpect(jsonPath("$.trade.requestAmount").value(12000))
                .andExpect(jsonPath("$.trade.paidAmount").value(12000))
                .andExpect(jsonPath("$.trade.paidAt").isString())
                .andExpect(jsonPath("$.trade.transferredAt").value("2026-12-01T01:00:00"))
                .andExpect(jsonPath("$.trade.completedAt").value("2026-12-01T02:00:00"))
                .andExpect(jsonPath("$.trade.paymentKey").doesNotExist())
                .andExpect(jsonPath("$.history").isEmpty());
        mvc.perform(get("/api/admin/purchase-issues/999").session(operator)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/purchase-issues/10").with(user("buyer"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/purchase-issues/10")).andExpect(status().isUnauthorized());
    }

    @Test
    void 기록이_없는_기존_거래의_결제와_양도와_인수시각을_임의로_채우지_않는다() throws Exception {
        운영_테스트용_신고를_접수한다();
        mvc.perform(get("/api/admin/purchase-issues/10").session(운영자로_로그인한다()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trade.paidAmount").doesNotExist())
                .andExpect(jsonPath("$.trade.transferredAt").doesNotExist())
                .andExpect(jsonPath("$.trade.completedAt").doesNotExist())
                .andExpect(jsonPath("$.history").isEmpty());
    }

    @Test
    void 검토와_기각은_처리자와_사유를_이력에_한_번씩_남긴다() throws Exception {
        운영_테스트용_신고를_접수한다();
        var operator = 운영자로_로그인한다();
        var review = 신고_상태_변경_요청(10, "SUBMITTED", "IN_REVIEW").session(operator);
        mvc.perform(review).andExpect(status().isNoContent());
        mvc.perform(review).andExpect(status().isNoContent());
        mvc.perform(신고_상태_변경_요청(10, "IN_REVIEW", "IN_REVIEW").session(operator))
                .andExpect(status().isNoContent());
        var reject = 신고_결정_요청(10, "IN_REVIEW", "REJECTED", "예약이 유효해요.").session(operator);
        mvc.perform(reject).andExpect(status().isNoContent());
        mvc.perform(reject).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/purchase-issues/10").session(operator))
                .andExpect(jsonPath("$.history.length()").value(2))
                .andExpect(jsonPath("$.history[0].action").value("IN_REVIEW"))
                .andExpect(jsonPath("$.history[0].actorLoginId").value("operator"))
                .andExpect(jsonPath("$.history[1].action").value("REJECTED"))
                .andExpect(jsonPath("$.history[1].actorNickname").value("Operator"))
                .andExpect(jsonPath("$.history[1].reason").value("예약이 유효해요."))
                .andExpect(jsonPath("$.history[1].createdAt").isString());
    }

    @Test
    void 전액취소_승인과_환불완료와_감점취소는_재시도해도_이력을_중복하지_않는다() throws Exception {
        운영_테스트용_신고를_접수한다();
        신고_거래의_승인된_결제를_저장한다();
        when(toss.cancelForReportedPurchase("issue-payment", "issue-order")).thenReturn(신고_전액_취소_응답());
        var operator = 운영자로_로그인한다();
        var approve = patch("/api/admin/purchase-issues/10/status").with(csrf()).session(operator)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"previousStatus":"SUBMITTED","status":"REFUND_APPROVED",
                         "decisionReason":"예약이 무효예요.","refundAmount":12000}
                        """);
        mvc.perform(approve).andExpect(status().isNoContent());
        mvc.perform(approve).andExpect(status().isNoContent());
        var reverse = post("/api/admin/purchase-issues/10/penalty-reversal").with(csrf()).session(operator)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"reason":"판매자 귀책이 없는 것으로 정정"}
                        """);
        mvc.perform(reverse).andExpect(status().isNoContent());
        mvc.perform(reverse).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/purchase-issues/10").session(operator))
                .andExpect(jsonPath("$.history.length()").value(3))
                .andExpect(jsonPath("$.history[0].action").value("REFUND_APPROVED"))
                .andExpect(jsonPath("$.history[0].amount").value(12000))
                .andExpect(jsonPath("$.history[0].actorLoginId").value("operator"))
                .andExpect(jsonPath("$.history[1].action").value("REFUNDED"))
                .andExpect(jsonPath("$.history[1].actorLoginId").doesNotExist())
                .andExpect(jsonPath("$.history[2].action").value("PENALTY_REVERSED"))
                .andExpect(jsonPath("$.history[2].reason").value("판매자 귀책이 없는 것으로 정정"));
        verify(toss).cancelForReportedPurchase("issue-payment", "issue-order");
    }

    @Test
    void 확인한_환불금액이_실제_결제금액과_다르면_승인과_이력저장을_막는다() throws Exception {
        운영_테스트용_신고를_접수한다();
        신고_거래의_승인된_결제를_저장한다();
        mvc.perform(patch("/api/admin/purchase-issues/10/status").with(csrf()).session(운영자로_로그인한다())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"previousStatus":"SUBMITTED","status":"REFUND_APPROVED",
                                 "decisionReason":"예약 무효","refundAmount":1}
                                """))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_issue_reports WHERE request_id = 10", String.class))
                .isEqualTo("SUBMITTED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_issue_history", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_issue_penalties", Integer.class)).isZero();
        verifyNoInteractions(toss);
    }

    @Test
    void 양도와_인수확인_시각은_최초_성공_시점에_기록하고_재시도해도_보존한다() throws Exception {
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE purchase_requests SET status = 'PAID' WHERE id = 10");
        jdbc.update("UPDATE products SET status = 'RESERVED' WHERE id = 1");
        var transfer = post("/api/me/purchase-requests/10/transfer").with(user("seller")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"transferDetails":"예약번호 ABC123"}
                        """);
        mvc.perform(transfer).andExpect(status().isNoContent());
        var transferredAt = jdbc.queryForObject("SELECT transferred_at FROM purchase_requests WHERE id = 10",
                LocalDateTime.class);
        assertThat(transferredAt).isNotNull();
        mvc.perform(transfer).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT transferred_at FROM purchase_requests WHERE id = 10",
                LocalDateTime.class)).isEqualTo(transferredAt);
        var confirm = post("/api/me/purchase-requests/10/confirm-receipt").with(user("buyer")).with(csrf());
        mvc.perform(confirm).andExpect(status().isNoContent());
        var completedAt = jdbc.queryForObject("SELECT completed_at FROM purchase_requests WHERE id = 10",
                LocalDateTime.class);
        assertThat(completedAt).isNotNull().isAfterOrEqualTo(transferredAt);
        mvc.perform(confirm).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT completed_at FROM purchase_requests WHERE id = 10",
                LocalDateTime.class)).isEqualTo(completedAt);
    }

    @Test
    void 매물과_회원관리와_대기집계는_운영자만_조회하고_변경한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        for (String url : List.of("/api/admin/overview", "/api/admin/products", "/api/admin/products/1",
                "/api/admin/products/1/issues", "/api/admin/members", "/api/admin/members/1",
                "/api/admin/members/1/trades", "/api/admin/members/1/issues")) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            mvc.perform(get(url).with(user("buyer"))).andExpect(status().isForbidden());
            mvc.perform(get(url).session(운영자로_로그인한다())).andExpect(status().isOk());
        }
        mvc.perform(운영_매물_중지_요청(0).with(user("buyer"))).andExpect(status().isForbidden());
        mvc.perform(운영_회원_제한_요청(2, true, 0).with(user("buyer"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/products/1/stop").session(운영자로_로그인한다())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"확인\",\"version\":0}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 접수와_검토와_환불대기를_전체집계하고_처리완료는_제외한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        상태별_조회용_신고를_저장한다(100, "SUBMITTED");
        상태별_조회용_신고를_저장한다(101, "IN_REVIEW");
        상태별_조회용_신고를_저장한다(102, "REFUND_APPROVED");
        상태별_조회용_신고를_저장한다(103, "REFUNDED");
        상태별_조회용_신고를_저장한다(104, "REJECTED");
        var operator = 운영자로_로그인한다();
        mvc.perform(get("/api/admin/overview").session(operator))
                .andExpect(jsonPath("$.submitted").value(2))
                .andExpect(jsonPath("$.inReview").value(1))
                .andExpect(jsonPath("$.refundPending").value(1));
        jdbc.update("DELETE FROM purchase_issue_reports");
        mvc.perform(get("/api/admin/overview").session(operator))
                .andExpect(jsonPath("$.submitted").value(0))
                .andExpect(jsonPath("$.inReview").value(0))
                .andExpect(jsonPath("$.refundPending").value(0));
    }

    @Test
    void 운영자가_판매중지하면_신규요청과_수락을_막고_사유이력을_한번만_남긴다() throws Exception {
        운영_테스트용_신고를_접수한다();
        jdbc.update("UPDATE products SET status = 'ON_SALE' WHERE id = 1");
        요청을_저장한다(11, 2);
        var operator = 운영자로_로그인한다();
        mvc.perform(운영_매물_중지_요청(99).session(operator)).andExpect(status().isConflict());
        var stop = 운영_매물_중지_요청(0).session(operator);
        mvc.perform(stop).andExpect(status().isNoContent());
        mvc.perform(stop).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/products/1").session(operator))
                .andExpect(jsonPath("$.product.status").value("STOPPED"))
                .andExpect(jsonPath("$.product.adminStopped").value(true))
                .andExpect(jsonPath("$.history.length()").value(1))
                .andExpect(jsonPath("$.history[0].reason").value("문제 매물 확인"))
                .andExpect(jsonPath("$.history[0].actorLoginId").value("operator"));
        mvc.perform(get("/api/products")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(post("/api/products/1/purchase-requests").with(user("operator")).with(csrf()))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/me/purchase-requests/11/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/admin/products").param("filter", "STOPPED").param("query", "Test")
                        .session(operator))
                .andExpect(jsonPath("$.items[0].id").value("1"));
    }

    @Test
    void 예약중_판매중지는_예약상태를_보존하고_예약만료뒤_재판매를_막는다() throws Exception {
        운영_테스트용_신고를_접수한다();
        jdbc.update("UPDATE products SET status = 'RESERVED' WHERE id = 1");
        jdbc.update("""
                UPDATE purchase_requests SET status = 'ACCEPTED', reservation_expires_at = TIMESTAMP '2000-01-01 00:00:00'
                WHERE id = 10
                """);
        mvc.perform(운영_매물_중지_요청(0).session(운영자로_로그인한다())).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("RESERVED");
        reservationExpiration.expireUnpaidReservations();
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class)).isEqualTo("STOPPED");
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class)).isEqualTo("EXPIRED");
    }

    @Test
    void 이용제한회원의_신규판매와_구매와_수락을_막고_기존거래_조회와_인수는_허용한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        var operator = 운영자로_로그인한다();
        var restrict = 운영_회원_제한_요청(2, true, 0).session(operator);
        mvc.perform(restrict).andExpect(status().isNoContent());
        mvc.perform(restrict).andExpect(status().isNoContent());
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer"))).andExpect(status().isOk());
        mvc.perform(post("/api/products/1/purchase-requests").with(user("buyer")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/products").with(user("buyer")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"새 매물","type":"STAY","price":12000,"capacity":2,
                                 "usageStartAt":"2099-02-01T00:00:00Z","usageEndAt":"2099-02-02T00:00:00Z",
                                 "saleEndsAt":"2099-01-31T00:00:00Z"}
                                """))
                .andExpect(status().isForbidden());
        요청을_저장한다(11, 2);
        mvc.perform(post("/api/me/purchase-requests/11/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isConflict());
        jdbc.update("DELETE FROM purchase_requests WHERE id = 11");
        jdbc.update("UPDATE purchase_issue_reports SET status = 'REJECTED' WHERE request_id = 10");
        jdbc.update("UPDATE purchase_requests SET status = 'TRANSFERRED' WHERE id = 10");
        jdbc.update("UPDATE products SET status = 'RESERVED' WHERE id = 1");
        mvc.perform(post("/api/me/purchase-requests/10/confirm-receipt").with(user("buyer")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/members/2").session(operator))
                .andExpect(jsonPath("$.member.tradingRestricted").value(true))
                .andExpect(jsonPath("$.member.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.history.length()").value(1));
    }

    @Test
    void 이용제한해제는_사유와_이력을_남기고_운영자계정은_제한하지_못한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        jdbc.update("UPDATE products SET status = 'ON_SALE' WHERE id = 1");
        var operator = 운영자로_로그인한다();
        mvc.perform(운영_회원_제한_요청(1, true, 0).session(operator)).andExpect(status().isNoContent());
        mvc.perform(post("/api/products/1/purchase-requests").with(user("operator")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/products")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(운영_회원_제한_요청(1, false, 0).session(operator)).andExpect(status().isConflict());
        var restore = 운영_회원_제한_요청(1, false, 1).session(operator);
        mvc.perform(restore).andExpect(status().isNoContent());
        mvc.perform(restore).andExpect(status().isNoContent());
        mvc.perform(get("/api/products")).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/admin/members/1").session(operator))
                .andExpect(jsonPath("$.member.tradingRestricted").value(false))
                .andExpect(jsonPath("$.history.length()").value(2));
        mvc.perform(운영_회원_제한_요청(3, true, 0).session(operator)).andExpect(status().isConflict());
    }

    @Test
    void 회원의_거래와_신고이력을_페이지별로_조회하고_판매자와_신고자를_구분한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        for (int index = 0; index < 21; index++) 상태별_조회용_신고를_저장한다(100 + index, "SUBMITTED");
        var operator = 운영자로_로그인한다();
        mvc.perform(get("/api/admin/members").param("query", "Seller").param("filter", "REPORTED").session(operator))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].reportCount").value(22))
                .andExpect(jsonPath("$.items[0].confirmedIssueCount").value(0));
        mvc.perform(get("/api/admin/members/1/trades").session(operator))
                .andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.hasNext").value(true));
        mvc.perform(get("/api/admin/members/2/issues").param("page", "1").session(operator))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].buyerId").value("2"))
                .andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(get("/api/admin/products/1/issues").session(operator))
                .andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.hasNext").value(true));
    }

    @Test
    void 운영처리의_빈사유와_잘못된_조회조건과_음수페이지는_거절한다() throws Exception {
        운영_테스트용_신고를_접수한다();
        var operator = 운영자로_로그인한다();
        mvc.perform(post("/api/admin/products/1/stop").session(operator).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"  \",\"version\":0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/members").param("page", "-1").session(operator)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/products").param("filter", "UNKNOWN").session(operator)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/products").param("query", "a".repeat(101)).session(operator)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/members/999").session(operator)).andExpect(status().isNotFound());
    }

    @Test
    void 거래제한과_매물중지후에도_기존거래_채팅과_운영자_환불은_처리할_수_있다() throws Exception {
        운영_테스트용_신고를_접수한다();
        신고_거래의_승인된_결제를_저장한다();
        var operator = 운영자로_로그인한다();
        mvc.perform(운영_회원_제한_요청(1, true, 0).session(operator)).andExpect(status().isNoContent());
        mvc.perform(운영_회원_제한_요청(2, true, 0).session(operator)).andExpect(status().isNoContent());
        mvc.perform(운영_매물_중지_요청(0).session(operator)).andExpect(status().isNoContent());
        mvc.perform(post("/api/products/1/chat-room").with(user("buyer")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/me/purchase-requests/10/chat-room").with(user("buyer")).with(csrf()))
                .andExpect(status().isOk());
        when(toss.cancelForReportedPurchase("issue-payment", "issue-order")).thenReturn(신고_전액_취소_응답());
        mvc.perform(신고_결정_요청(10, "SUBMITTED", "REFUND_APPROVED", "무효 예약 확인").session(operator))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].issueStatus").value("REFUNDED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type IN "
                + "('PURCHASE_ISSUE_REFUNDED','PURCHASE_SALE_ISSUE_REFUNDED')", Integer.class)).isEqualTo(2);
    }

    private MockHttpServletRequestBuilder 운영_매물_중지_요청(int version) throws Exception {
        return post("/api/admin/products/1/stop").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(TestFixtures.OBJECT_MAPPER.writeValueAsString(Map.of("version", version, "reason", "문제 매물 확인")));
    }

    private MockHttpServletRequestBuilder 운영_회원_제한_요청(long memberId, boolean restricted, int version) throws Exception {
        return post("/api/admin/members/{id}/restriction", memberId).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(TestFixtures.OBJECT_MAPPER.writeValueAsString(Map.of(
                        "version", version, "reason", "반복 위반 확인 또는 정정", "restricted", restricted)));
    }

    private void 운영_테스트용_신고를_접수한다() throws Exception {
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, status, member_role, created_at)
                VALUES (3, 'operator', '{noop}purchase-issue-test', 'operator@example.com', 'Operator',
                           'ACTIVE', 'ADMIN', CURRENT_TIMESTAMP),
                       (4, 'inactive-operator', 'unused', 'inactive@example.com', 'Inactive',
                           'WITHDRAWN', 'ADMIN', CURRENT_TIMESTAMP)
                """);
        완료된_구매_거래를_저장한다();
        jdbc.update("""
                INSERT INTO purchase_issue_reports (request_id, reason, description, created_at)
                VALUES (10, 'INVALID_RESERVATION', '예약을 확인할 수 없어요.', CURRENT_TIMESTAMP)
                """);
    }

    private MockHttpSession 운영자로_로그인한다() throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/login").with(csrf())
                        .param("loginId", "operator")
                        .param("password", "purchase-issue-test"))
                .andExpect(status().isNoContent())
                .andReturn().getRequest().getSession(false);
    }

    private MockHttpServletRequestBuilder 신고_상태_변경_요청(long requestId, String previousStatus, String issueStatus) {
        return patch("/api/admin/purchase-issues/{requestId}/status", requestId).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"previousStatus":"%s","status":"%s"}
                        """.formatted(previousStatus, issueStatus));
    }

    private MockHttpServletRequestBuilder 신고_결정_요청(long requestId, String previousStatus, String issueStatus,
                                                       String decisionReason) {
        return patch("/api/admin/purchase-issues/{requestId}/status", requestId).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(TestFixtures.OBJECT_MAPPER.writeValueAsString(
                        Map.of("previousStatus", previousStatus, "status", issueStatus,
                                "decisionReason", decisionReason)));
    }

    @Test
    void 숨긴_거래는_구매자와_판매자가_각자_기본_목록으로_돌릴_수_있다() throws Exception {
        완료된_구매_거래를_저장한다();
        String request = "/api/me/purchase-requests/10";
        String sent = "/api/me/purchase-requests/sent";
        String received = "/api/me/purchase-requests/received";
        mvc.perform(post(request + "/hide").with(user("buyer")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post(request + "/hide").with(user("seller")).with(csrf())).andExpect(status().isNoContent());

        var restoreBuyer = post(request + "/restore").with(user("buyer")).with(csrf());
        mvc.perform(restoreBuyer).andExpect(status().isNoContent());
        mvc.perform(restoreBuyer).andExpect(status().isNoContent());
        mvc.perform(get(sent).with(user("buyer"))).andExpect(jsonPath("$[0].status").value("COMPLETED"));
        mvc.perform(get(sent + "?hidden=true").with(user("buyer"))).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(received).with(user("seller"))).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(received + "?hidden=true").with(user("seller")))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"));

        mvc.perform(post(request + "/restore").with(user("seller")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(received).with(user("seller"))).andExpect(jsonPath("$[0].status").value("COMPLETED"));
        mvc.perform(get(received + "?hidden=true").with(user("seller"))).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void 종료_거래를_숨겨도_상대방의_목록은_유지되고_진행_중인_신고는_다시_표시된다() throws Exception {
        요청을_저장한다(10, 2);
        var hide = post("/api/me/purchase-requests/10/hide").with(user("seller")).with(csrf());
        mvc.perform(hide).andExpect(status().isConflict());
        jdbc.update("UPDATE purchase_requests SET status = 'COMPLETED' WHERE id = 10");
        mvc.perform(hide).andExpect(status().isNoContent());
        mvc.perform(hide).andExpect(status().isNoContent());

        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/me/purchase-requests/received?hidden=true").with(user("seller")))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(문제_신고_요청("buyer", "OTHER", "전달된 티켓을 확인해 주세요."))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/me/purchase-requests/received").with(user("seller")))
                .andExpect(jsonPath("$[0].issueStatus").value("SUBMITTED"));
        mvc.perform(hide).andExpect(status().isConflict());
    }

    @Test
    void 채팅방을_나가도_상대방은_대화를_볼_수_있고_구매자는_상품에서_다시_열_수_있다() throws Exception {
        jdbc.update("""
                INSERT INTO chat_rooms (id, product_id, buyer_id, seller_id, created_at)
                VALUES (10, 1, 2, 1, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO chat_messages (room_id, sender_id, body, created_at)
                VALUES (10, 2, '티켓 문의합니다.', CURRENT_TIMESTAMP)
                """);
        var leave = post("/api/chat/rooms/10/leave").with(user("buyer")).with(csrf());
        mvc.perform(leave).andExpect(status().isNoContent());
        mvc.perform(leave).andExpect(status().isNoContent());
        mvc.perform(get("/api/chat/rooms").with(user("buyer"))).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/chat/rooms/10/messages").with(user("buyer"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/chat/rooms").with(user("seller"))).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/chat/rooms/10/messages").with(user("seller")))
                .andExpect(jsonPath("$[0].body").value("티켓 문의합니다."));
        mvc.perform(post("/api/products/1/chat-room").with(user("buyer")).with(csrf()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/chat/rooms").with(user("buyer"))).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void 상대방의_새_메시지로_나간_방이_다시_뜨고_이전_안_읽은_메시지는_세지_않는다() throws Exception {
        jdbc.update("""
                INSERT INTO chat_rooms (id, product_id, buyer_id, seller_id, created_at)
                VALUES (10, 1, 2, 1, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO chat_messages (room_id, sender_id, body, created_at)
                VALUES (10, 2, '티켓 문의합니다.', CURRENT_TIMESTAMP),
                       (10, 1, '이전에 보낸 안내입니다.', CURRENT_TIMESTAMP)
                """);
        long oldMessageId = jdbc.queryForObject(
                "SELECT id FROM chat_messages WHERE room_id = 10 AND sender_id = 1", Long.class);
        String rooms = "/api/chat/rooms";
        String room = rooms + "/10";
        mvc.perform(get(rooms).with(user("buyer"))).andExpect(jsonPath("$[0].unreadCount").value(1));
        mvc.perform(get(rooms).with(user("buyer"))).andExpect(jsonPath("$[0].myRole").value("BUYER"))
                .andExpect(jsonPath("$[0].productStatus").isNotEmpty()).andExpect(jsonPath("$[0].productType").isNotEmpty());
        mvc.perform(get(rooms).with(user("seller"))).andExpect(jsonPath("$[0].myRole").value("SELLER"))
                .andExpect(jsonPath("$[0].otherMemberId").isNumber());
        mvc.perform(post(room + "/leave").with(user("buyer")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(rooms).with(user("buyer"))).andExpect(jsonPath("$").isEmpty());

        mvc.perform(post(room + "/messages").with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"body":"새 양도 안내입니다."}
                                """))
                .andExpect(status().isCreated());
        verify(socketHandler).sendChatMessageEvent("buyer", 10L);
        mvc.perform(get(rooms).with(user("buyer")))
                .andExpect(jsonPath("$[0].lastMessage").value("새 양도 안내입니다."))
                .andExpect(jsonPath("$[0].unreadCount").value(1));
        mvc.perform(get(room + "/messages").with(user("buyer")))
                .andExpect(jsonPath("$[2].body").value("새 양도 안내입니다."));

        long newMessageId = jdbc.queryForObject("SELECT MAX(id) FROM chat_messages WHERE room_id = 10", Long.class);
        mvc.perform(post(room + "/messages/read").with(user("buyer")).with(csrf())
                        .param("throughMessageId", Long.toString(newMessageId)))
                .andExpect(status().isNoContent());
        mvc.perform(get(rooms).with(user("buyer"))).andExpect(jsonPath("$[0].unreadCount").value(0));
        assertThat(jdbc.queryForObject("SELECT read_at FROM chat_messages WHERE id = ?", Object.class, oldMessageId))
                .isNull();
    }

    private void 완료된_구매_거래를_저장한다() {
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE purchase_requests SET status = 'COMPLETED' WHERE id = 10");
        jdbc.update("UPDATE products SET status = 'SOLD' WHERE id = 1");
    }

    private MockHttpServletRequestBuilder 문제_신고_요청(String loginId, String reason, String description) {
        return post("/api/me/purchase-requests/10/issue-report").with(user(loginId)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"reason":"%s","description":"%s"}
                        """.formatted(reason, description));
    }

    @Test
    void 구매자가_인수_확인하면_거래를_완료하고_판매자에게_한_번만_알린다() throws Exception {
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE products SET status = 'RESERVED' WHERE id = 1");
        jdbc.update("UPDATE purchase_requests SET status = 'TRANSFERRED' WHERE id = 10");
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'other', 'unused', 'other@example.com', 'Other', CURRENT_TIMESTAMP)
                """);
        String url = "/api/me/purchase-requests/10/confirm-receipt";
        mvc.perform(post(url).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(url).with(user("seller")).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post(url).with(user("other")).with(csrf())).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("TRANSFERRED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class))
                .isEqualTo("RESERVED");

        mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isNoContent());
        var completedAt = jdbc.queryForObject("SELECT updated_at FROM purchase_requests WHERE id = 10",
                java.time.LocalDateTime.class);
        mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT updated_at FROM purchase_requests WHERE id = 10",
                java.time.LocalDateTime.class)).isEqualTo(completedAt);
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class))
                .isEqualTo("SOLD");
        assertThat(jdbc.queryForList("SELECT CONCAT(member_id, ':', type) FROM notifications", String.class))
                .containsExactly("1:PURCHASE_COMPLETED");
        String notificationUrl = "/api/me/purchase-notifications";
        mvc.perform(get(notificationUrl).with(user("seller")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("PURCHASE_COMPLETED"));
        mvc.perform(get(notificationUrl).with(user("buyer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        long notificationId = jdbc.queryForObject("SELECT id FROM notifications", Long.class);
        mvc.perform(post(notificationUrl + "/{id}/read", notificationId).with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(notificationUrl).with(user("seller")))
                .andExpect(jsonPath("$.length()").value(0));
        verify(socketHandler).sendPurchaseNotification("seller", 10L);
    }

    @Test
    void 양도_전에는_인수_확인을_거절하고_상품을_판매_완료할_수_없으면_거래도_되돌린다() throws Exception {
        요청을_저장한다(10, 2);
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'waiting-buyer', 'unused', 'waiting@example.com', 'Waiting', CURRENT_TIMESTAMP)
                """);
        요청을_저장한다(11, 3);
        jdbc.update("UPDATE products SET status = 'RESERVED' WHERE id = 1");
        jdbc.update("UPDATE purchase_requests SET status = 'PAID' WHERE id = 10");
        String url = "/api/me/purchase-requests/10/confirm-receipt";
        mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("PAID");

        jdbc.update("UPDATE purchase_requests SET status = 'TRANSFERRED' WHERE id = 10");
        jdbc.update("UPDATE products SET status = 'ON_SALE' WHERE id = 1");
        mvc.perform(post(url).with(user("buyer")).with(csrf())).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("TRANSFERRED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class))
                .isEqualTo("ON_SALE");
        assertThat(구매_요청_상태를_조회한다(11)).isEqualTo("REQUESTED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isZero();
        verifyNoInteractions(socketHandler);
    }

    @Test
    void 전자티켓_자동_전달을_선택했는데_파일이_없으면_등록을_거절한다() throws Exception {
        mvc.perform(post("/api/products").with(user("seller")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(new String(전자티켓_상품().getBytes(), StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE title = 'Electronic ticket'", Integer.class))
                .isZero();
    }

    @Test
    void 수동_전달_방식은_구분해서_저장하고_기존_매물도_조회한다() throws Exception {
        for (String method : new String[]{"INSTRUCTIONS", "PHYSICAL"}) {
            String json = new String(전자티켓_상품().getBytes(), StandardCharsets.UTF_8).replace("ELECTRONIC_AUTO", method)
                    .replace("Electronic ticket", method);
            mvc.perform(post("/api/products").with(user("seller")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isCreated());
            long id = jdbc.queryForObject("SELECT id FROM products WHERE title = ?", Long.class, method);
            mvc.perform(get("/api/products/" + id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deliveryMethod").value(method));
        }
        mvc.perform(get("/api/products/1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryMethod").value("MANUAL"));
        jdbc.update("INSERT INTO electronic_tickets (product_id, contents) VALUES (1, ?)", new byte[]{1});
        mvc.perform(get("/api/products/1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryMethod").value("ELECTRONIC_AUTO"));
    }

    private MockMultipartFile 전자티켓_상품() {
        return new MockMultipartFile("product", "", "application/json", """
                {"title":"Electronic ticket","type":"TICKET","deliveryMethod":"ELECTRONIC_AUTO","price":12000,"capacity":2,
                 "usageStartAt":"2099-02-01T00:00:00Z","usageEndAt":"2099-02-02T00:00:00Z",
                 "saleEndsAt":"2099-01-01T00:00:00Z"}
                """.getBytes(StandardCharsets.UTF_8));
    }

    private String 결제를_준비한다() throws Exception {
        요청을_저장한다(10, 2);
        mvc.perform(post("/api/me/purchase-requests/10/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        when(toss.testClientKey()).thenReturn("test_ck_example");
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/me/purchase-requests/10/payment/prepare").with(user("buyer")).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.amount").value(12000));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_payments", Integer.class)).isEqualTo(1);
        return jdbc.queryForObject("SELECT order_id FROM purchase_payments WHERE request_id = 10", String.class);
    }

    private String 결제_본문(String orderId, int amount) {
        return """
                {"paymentKey":"payment-key","orderId":"%s","amount":%d}
                """.formatted(orderId, amount);
    }

    @Test
    void 로그인한_수신자만_구매_알림을_조회하고_읽음_처리한다() throws Exception {
        jdbc.update("""
                INSERT INTO notifications (id, member_id, product_id, type, title, created_at)
                VALUES (901, 1, 1, 'PURCHASE_REQUESTED', '구매 요청', CURRENT_TIMESTAMP),
                       (902, 2, 1, 'PURCHASE_ACCEPTED', '수락 알림', CURRENT_TIMESTAMP),
                       (903, 1, 1, 'CHAT_MESSAGE', '채팅 알림', CURRENT_TIMESTAMP)
                """);
        String url = "/api/me/purchase-notifications";

        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).with(user("seller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("901"))
                .andExpect(jsonPath("$[0].productTitle").value("Test stay"));
        mvc.perform(post(url + "/901/read").with(user("buyer")).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE read_at IS NOT NULL",
                Integer.class)).isZero();

        mvc.perform(post(url + "/901/read").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(post(url + "/901/read").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(url).with(user("seller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(url).with(user("buyer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("902"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE read_at IS NOT NULL",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void 구매_요청과_수락을_재시도해도_수신자별_알림은_한_건만_저장된다() throws Exception {
        String createUrl = "/api/products/1/purchase-requests";
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(createUrl).with(user("buyer")).with(csrf()))
                    .andExpect(status().isOk());
        }
        long requestId = jdbc.queryForObject("SELECT id FROM purchase_requests", Long.class);
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/me/purchase-requests/{id}/accept", requestId)
                            .with(user("seller")).with(csrf()))
                    .andExpect(status().isNoContent());
        }

        assertThat(jdbc.queryForList("SELECT CONCAT(member_id, ':', type) FROM notifications", String.class))
                .containsExactlyInAnyOrder("1:PURCHASE_REQUESTED", "2:PURCHASE_ACCEPTED");
        verify(socketHandler).sendPurchaseNotification("seller", requestId);
        verify(socketHandler).sendPurchaseNotification("buyer", requestId);
    }

    @Test
    void 거절을_재시도해도_구매자에게만_알림이_한_번_간다() throws Exception {
        요청을_저장한다(10, 2);
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/me/purchase-requests/10/reject").with(user("seller")).with(csrf()))
                    .andExpect(status().isNoContent());
        }

        assertThat(jdbc.queryForList("SELECT CONCAT(member_id, ':', type) FROM notifications", String.class))
                .containsExactly("2:PURCHASE_REJECTED");
        verify(socketHandler).sendPurchaseNotification("buyer", 10L);
    }

    @Test
    void 커밋_전에는_소켓을_보내지_않고_롤백하면_알림과_요청이_사라진다() {
        transactionTemplate.executeWithoutResult(transaction -> {
            purchaseRequestService.requestPurchase(1L, "buyer");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isEqualTo(1);
            verifyNoInteractions(socketHandler);
            transaction.setRollbackOnly();
        });

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_requests", Integer.class)).isZero();
        verifyNoInteractions(socketHandler);
    }

    @Test
    void 예약_상품은_수락된_구매자와_판매자만_볼_수_있다() throws Exception {
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'other-buyer', 'unused', 'other-buyer@example.com', 'Other Buyer', CURRENT_TIMESTAMP)
                """);
        요청을_저장한다(10, 2);
        요청을_저장한다(11, 3);
        mvc.perform(post("/api/me/purchase-requests/10/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());

        String url = "/api/products/1";
        mvc.perform(get(url).with(user("buyer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESERVED"));
        mvc.perform(get(url).with(user("seller"))).andExpect(status().isOk());
        mvc.perform(get(url).with(user("other-buyer"))).andExpect(status().isNotFound());
        mvc.perform(get(url)).andExpect(status().isNotFound());
    }

    @Test
    void 판매자는_다른_판매자의_요청을_볼_수_없다() throws Exception {
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'other-seller', 'unused', 'other-seller@example.com', 'Other Seller', CURRENT_TIMESTAMP),
                       (4, 'second-buyer', 'unused', 'second-buyer@example.com', 'Second Buyer', CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO products (id, title, type, price, usage_start_at, usage_end_at,
                                      capacity, status, sale_ends_at, created_at, seller_id)
                SELECT 2, 'Other stay', type, price, usage_start_at, usage_end_at,
                       capacity, status, sale_ends_at, created_at, 3
                FROM products WHERE id = 1
                """);

        mvc.perform(post("/api/products/1/purchase-requests").with(user("buyer")).with(csrf()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/products/1/purchase-requests").with(user("second-buyer")).with(csrf()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/products/2/purchase-requests").with(user("buyer")).with(csrf()))
                .andExpect(status().isOk());

        String url = "/api/me/purchase-requests/received";
        mvc.perform(get(url).with(user("seller")).param("sellerId", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].productId").value(1))
                .andExpect(jsonPath("$[1].productId").value(1))
                .andExpect(jsonPath("$[*].buyerNickname", containsInAnyOrder("Buyer", "Second Buyer")))
                .andExpect(jsonPath("$[0].productTitle").value("Test stay"))
                .andExpect(jsonPath("$[0].priceSnapshot").value(12000))
                .andExpect(jsonPath("$[0].status").value("REQUESTED"))
                .andExpect(jsonPath("$[0].createdAt").isString());

        mvc.perform(get(url).with(user("other-seller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].productId").value(2));
    }

    @Test
    void 받은_요청이_없으면_빈_목록을_반환하고_비로그인은_거절한다() throws Exception {
        String url = "/api/me/purchase-requests/received";
        mvc.perform(get(url).with(user("seller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
    }

    @Test
    void 구매자는_자신이_보낸_요청의_수락과_거절_결과만_조회한다() throws Exception {
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'other-buyer', 'unused', 'other-buyer@example.com', 'Other Buyer', CURRENT_TIMESTAMP)
                """);
        요청을_저장한다(10, 2);
        요청을_저장한다(11, 3);
        mvc.perform(post("/api/me/purchase-requests/10/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/me/purchase-requests/11/reject").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());

        String url = "/api/me/purchase-requests/sent";
        mvc.perform(get(url).with(user("buyer")).param("buyerId", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(10))
                .andExpect(jsonPath("$[0].sellerNickname").value("Seller"))
                .andExpect(jsonPath("$[0].status").value("ACCEPTED"));
        mvc.perform(get(url).with(user("other-buyer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(11))
                .andExpect(jsonPath("$[0].status").value("REJECTED"));
        mvc.perform(get(url).with(user("seller")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
    }

    @Test
    void 같은_상품의_두_요청을_동시에_수락하면_한_건만_성공한다() throws Exception {
        jdbc.update("""
                INSERT INTO members (id, login_id, password_hash, email, nickname, created_at)
                VALUES (3, 'other-buyer', 'unused', 'other-buyer@example.com', 'Other Buyer', CURRENT_TIMESTAMP)
                """);
        요청을_저장한다(10, 2);
        요청을_저장한다(11, 3);

        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = executor.submit(() -> 동시에_수락한다(start, 10));
            Future<Integer> second = executor.submit(() -> 동시에_수락한다(start, 11));

            assertThat(java.util.List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(204, 409);
            assertThat(jdbc.queryForList("SELECT status FROM purchase_requests WHERE product_id = 1", String.class))
                    .containsExactlyInAnyOrder("ACCEPTED", "REQUESTED");
            assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class))
                    .isEqualTo("RESERVED");
            assertThat(jdbc.queryForObject("SELECT version FROM products WHERE id = 1", Integer.class))
                    .isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void 판매자만_거절할_수_있고_거절은_상품을_예약하지_않는다() throws Exception {
        요청을_저장한다(10, 2);
        String url = "/api/me/purchase-requests/10";
        mvc.perform(post(url + "/reject").with(user("buyer")).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post(url + "/reject").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(post(url + "/reject").with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(post(url + "/accept").with(user("seller")).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT status FROM purchase_requests WHERE id = 10", String.class))
                .isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = 1", String.class))
                .isEqualTo("ON_SALE");
    }

    private int 동시에_수락한다(CyclicBarrier start, int id) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        return mvc.perform(post("/api/me/purchase-requests/{requestId}/accept", id)
                        .with(user("seller")).with(csrf()))
                .andReturn().getResponse().getStatus();
    }

    private void 요청을_저장한다(int id, int buyerId) {
        jdbc.update("""
                INSERT INTO purchase_requests
                    (id, product_id, buyer_id, seller_id, price_snapshot, status, created_at, updated_at)
                VALUES (?, 1, ?, 1, 12000, 'REQUESTED', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, id, buyerId);
    }

    @ParameterizedTest
    @CsvSource({"true,CANCELED", "false,EXPIRED"})
    void 철회나_결제_만료_후_다시_요청하면_이력을_보존하고_새_결제_주문을_만든다(
            boolean withdraw, String previousStatus) throws Exception {
        long previousId = 새_구매_요청을_수락한다();
        String previousOrder = 요청의_결제_주문을_준비한다(previousId);
        when(toss.findPaymentByOrderId(previousOrder)).thenReturn(Optional.empty());
        if (withdraw) {
            mvc.perform(post("/api/me/purchase-requests/{id}/withdraw", previousId).with(user("buyer")).with(csrf()))
                    .andExpect(status().isNoContent());
        } else {
            결제_기한을_과거로_설정한다(previousId);
            reservationExpiration.expireUnpaidReservations();
        }
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].canRequestAgain").value(true));
        jdbc.update("UPDATE products SET price = 15000 WHERE id = 1");

        mvc.perform(post("/api/products/1/purchase-requests").with(user("buyer")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REQUESTED"))
                .andExpect(jsonPath("$.priceSnapshot").value(15000));
        long newId = jdbc.queryForObject("SELECT id FROM purchase_requests WHERE status = 'REQUESTED'", Long.class);
        assertThat(newId).isNotEqualTo(previousId);
        assertThat(구매_요청_상태를_조회한다(previousId)).isEqualTo(previousStatus);
        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[*].canRequestAgain", containsInAnyOrder(false, false)));

        mvc.perform(post("/api/me/purchase-requests/{id}/accept", newId).with(user("seller")).with(csrf()))
                .andExpect(status().isNoContent());
        String newOrder = 요청의_결제_주문을_준비한다(newId);
        assertThat(newOrder).isNotEqualTo(previousOrder);
        assertThat(jdbc.queryForObject("SELECT order_id FROM purchase_payments WHERE request_id = ?",
                String.class, previousId)).isEqualTo(previousOrder);

        mvc.perform(post("/api/me/purchase-requests/{id}/payment", previousId).with(user("buyer")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(결제_본문(previousOrder, 12000)))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/me/purchase-requests/{id}/payment", newId).with(user("buyer")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(결제_본문(previousOrder, 15000)))
                .andExpect(status().isBadRequest());
        assertThat(구매_요청_상태를_조회한다(newId)).isEqualTo("ACCEPTED");
    }

    @ParameterizedTest
    @CsvSource({"RESERVED,false", "SOLD,false", "STOPPED,false", "ON_SALE,true"})
    void 철회한_요청이_있어도_판매중이_아니거나_마감이_지나면_다시_요청할_수_없다(
            String productStatus, boolean saleEnded) throws Exception {
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE purchase_requests SET status = 'CANCELED' WHERE id = 10");
        jdbc.update("UPDATE products SET status = ? WHERE id = 1", productStatus);
        if (saleEnded) {
            jdbc.update("UPDATE products SET sale_ends_at = ? WHERE id = 1",
                    LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        }

        mvc.perform(get("/api/me/purchase-requests/sent").with(user("buyer")))
                .andExpect(jsonPath("$[0].canRequestAgain").value(false));
        mvc.perform(post("/api/products/1/purchase-requests").with(user("buyer")).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_requests", Integer.class)).isEqualTo(1);
    }

    @Test
    void 거절된_요청이나_결제_취소가_완료된_요청은_자동으로_다시_생성하지_않는다() throws Exception {
        요청을_저장한다(10, 2);
        jdbc.update("UPDATE purchase_requests SET status = 'REJECTED' WHERE id = 10");
        mvc.perform(post("/api/products/1/purchase-requests").with(user("buyer")).with(csrf()))
                .andExpect(jsonPath("$.id").value(10)).andExpect(jsonPath("$.status").value("REJECTED"));
        jdbc.update("""
                UPDATE purchase_requests SET status = 'CANCELED', cancellation_requested_at = CURRENT_TIMESTAMP
                WHERE id = 10
                """);
        mvc.perform(post("/api/products/1/purchase-requests").with(user("buyer")).with(csrf()))
                .andExpect(jsonPath("$.id").value(10)).andExpect(jsonPath("$.status").value("CANCELED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_requests", Integer.class)).isEqualTo(1);
    }

    private String 요청의_결제_주문을_준비한다(long requestId) throws Exception {
        when(toss.testClientKey()).thenReturn("test_ck_example");
        mvc.perform(post("/api/me/purchase-requests/{id}/payment/prepare", requestId)
                        .with(user("buyer")).with(csrf()))
                .andExpect(status().isOk());
        return jdbc.queryForObject("SELECT order_id FROM purchase_payments WHERE request_id = ?",
                String.class, requestId);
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

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void 같은_구매자가_동시에_요청해도_진행_중인_요청은_한_건만_저장된다(boolean reRequest) throws Exception {
        if (reRequest) {
            요청을_저장한다(10, 2);
            jdbc.update("UPDATE purchase_requests SET status = 'CANCELED' WHERE id = 10");
        }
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
                    .isEqualTo(reRequest ? 2 : 1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_requests WHERE status = 'REQUESTED'",
                    Integer.class)).isEqualTo(1);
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
