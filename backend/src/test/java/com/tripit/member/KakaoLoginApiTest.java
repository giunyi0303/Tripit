package com.tripit.member;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"KAKAO_LOGIN_CLIENT_ID=", "tripit.product-photo.initial-delay=PT1H"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(KakaoLoginApiTest.ProviderConfig.class)
class KakaoLoginApiTest {
    private static final AtomicReference<String> profile = new AtomicReference<>();
    private static final AtomicReference<String> tokenRequest = new AtomicReference<>();
    private static final java.util.concurrent.atomic.AtomicInteger unlinkCalls = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger unlinkStatus = new java.util.concurrent.atomic.AtomicInteger(200);
    private static final HttpServer provider = startProvider();
    @org.springframework.test.context.DynamicPropertySource
    static void providerProperties(org.springframework.test.context.DynamicPropertyRegistry registry) {
        registry.add("tripit.auth.kakao.unlink-url", () -> "http://127.0.0.1:" + provider.getAddress().getPort() + "/unlink");
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired KakaoMemberService kakaoMembers;

    static HttpServer startProvider() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/token", exchange -> {
                tokenRequest.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] body = "{\"access_token\":\"test-token\",\"token_type\":\"Bearer\",\"expires_in\":3600}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.createContext("/me", exchange -> {
                byte[] body = profile.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.createContext("/unlink", exchange -> {
                unlinkCalls.incrementAndGet();
                int status = "Bearer test-token".equals(exchange.getRequestHeaders().getFirst("Authorization")) ? unlinkStatus.get() : 401;
                byte[] body = "{\"id\":123456789}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ProviderConfig {
        @Bean
        ClientRegistrationRepository testKakaoRegistration() {
            String base = "http://127.0.0.1:" + provider.getAddress().getPort();
            return new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId("kakao")
                    .clientId("test-client").clientSecret("test-secret")
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("http://localhost:8080/login/oauth2/code/kakao")
                    .scope("profile_nickname").authorizationUri(base + "/authorize")
                    .tokenUri(base + "/token").userInfoUri(base + "/me")
                    .userNameAttributeName("id").clientName("Kakao").build());
        }
    }

    @BeforeEach
    void setUp() {
        jdbc.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP FOR \"com.tripit.support.TestFixtures.utcTimestamp\"");
        jdbc.update("DELETE FROM members WHERE login_id LIKE 'kakao_%' OR login_id = 'local-kakao-test'");
        profile.set("{\"id\":123456789,\"kakao_account\":{\"profile\":{\"nickname\":\"Kakao Test\"}}}");
        tokenRequest.set(null);
        unlinkCalls.set(0);
        unlinkStatus.set(200);
    }

    @AfterAll
    static void stopProvider() { provider.stop(0); }

    MvcResult callback() throws Exception {
        MvcResult start = mvc.perform(get("/oauth2/authorization/kakao"))
                .andExpect(status().is3xxRedirection()).andReturn();
        String query = URI.create(start.getResponse().getRedirectedUrl()).getRawQuery();
        String state = Arrays.stream(query.split("&")).filter(value -> value.startsWith("state="))
                .map(value -> URLDecoder.decode(value.substring(6), StandardCharsets.UTF_8)).findFirst().orElseThrow();
        return mvc.perform(get("/login/oauth2/code/kakao").param("code", "test-code").param("state", state)
                .session((MockHttpSession) start.getRequest().getSession(false)))
                .andExpect(status().is3xxRedirection()).andReturn();
    }

    @Test
    void readinessIsPublicWhileMemberApiStillRequiresLogin() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void callbackCreatesInternalMemberSessionAndRepeatLoginReusesIt() throws Exception {
        MvcResult result = callback();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("http://localhost:5173/#/");
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        String loginId = jdbc.queryForObject("SELECT login_id FROM members WHERE login_id LIKE 'kakao_%'", String.class);
        assertThat(jdbc.queryForObject("SELECT member_role FROM members WHERE login_id = ?", String.class, loginId)).isEqualTo("USER");
        mvc.perform(get("/api/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.loginId").value(loginId)).andExpect(jsonPath("$.nickname").value("Kakao Test"))
                .andExpect(jsonPath("$.loginProvider").value("KAKAO"))
                .andExpect(jsonPath("$.passwordChangeAllowed").value(false));
        mvc.perform(get("/api/admin/purchase-issues/access").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canManageIssues").value(false));
        mvc.perform(get("/api/admin/members").session(session)).andExpect(status().isForbidden());
        assertThat(tokenRequest.get()).contains("client_secret=test-secret", "code=test-code");
        jdbc.update("UPDATE members SET nickname = 'Custom nickname' WHERE login_id = ?", loginId);
        callback();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_oauth_accounts", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT nickname FROM members WHERE login_id = ?", String.class, loginId)).isEqualTo("Custom nickname");
        assertThat(jdbc.queryForObject("SELECT password_hash FROM members WHERE login_id = ?", String.class, loginId)).isNull();
        assertThat(jdbc.queryForObject("SELECT email FROM members WHERE login_id = ?", String.class, loginId)).isNull();
        mvc.perform(post("/api/login").with(csrf()).param("loginId", loginId).param("password", "anything"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/logout").session(session).with(csrf())).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void withdrawalAndRejoinCreateFreshMemberAndKeepOldListingsAndScoreSeparate() throws Exception {
        MockHttpSession original = kakaoSession();
        long previous = jdbc.queryForObject("SELECT member_id FROM member_oauth_accounts", Long.class);
        mvc.perform(patch("/api/me").session(original).with(csrf())
                        .contentType("application/json").content("{\"nickname\":\"이전 닉네임\"}"))
                .andExpect(status().isOk());
        jdbc.update("INSERT INTO members(login_id,password_hash,email,nickname,created_at) VALUES('local-kakao-test',?,'rejoin-buyer@tripit.example','Buyer',CURRENT_TIMESTAMP)",passwords.encode("password123"));
        long buyer = jdbc.queryForObject("SELECT id FROM members WHERE login_id='local-kakao-test'",Long.class);
        for (long product : new long[]{998881,998882}) {
            jdbc.update("INSERT INTO products(id,title,type,price,usage_start_at,usage_end_at,capacity,status,sale_ends_at,created_at,seller_id) VALUES(?,'Rejoin fixture','STAY',100,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,1,?,DATEADD('DAY',2,CURRENT_TIMESTAMP),CURRENT_TIMESTAMP,?)",
                    product, product==998881 ? "ON_SALE" : "SOLD",previous);
        }
        try {
            jdbc.update("INSERT INTO purchase_requests(product_id,buyer_id,seller_id,price_snapshot,status,created_at,updated_at) VALUES(998882,?,?,100,'COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",buyer,previous);
            mvc.perform(get("/api/members/"+previous+"/profile")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.tradeScore").value(1));
            original = reauthenticate(original);
            mvc.perform(withdrawal(original,true)).andExpect(status().isNoContent());
            MvcResult joined = callback();
            MockHttpSession fresh = (MockHttpSession) joined.getRequest().getSession(false);
            long current = jdbc.queryForObject("SELECT member_id FROM member_oauth_accounts",Long.class);
            assertThat(current).isNotEqualTo(previous);
            mvc.perform(get("/api/me").session(fresh)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.memberId").value(current))
                    .andExpect(jsonPath("$.nicknameSetupRequired").value(true));
            mvc.perform(get("/api/members/"+current+"/profile")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.tradeScore").value(0))
                    .andExpect(jsonPath("$.clipCount").value(0))
                    .andExpect(jsonPath("$.completedSales").value(0));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE seller_id=?",Integer.class,current)).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id=998881",String.class)).isEqualTo("STOPPED");
            assertThat(jdbc.queryForObject("SELECT seller_id FROM purchase_requests WHERE product_id=998882",Long.class)).isEqualTo(previous);
            assertThat(jdbc.queryForObject("SELECT status FROM members WHERE id=?",String.class,previous)).isEqualTo("WITHDRAWN");
            assertThat(jdbc.queryForObject("SELECT nickname FROM members WHERE id=?",String.class,previous)).isEqualTo("이전 닉네임");
            mvc.perform(patch("/api/me").session(fresh).with(csrf())
                            .contentType("application/json").content("{\"nickname\":\"새 닉네임\"}"))
                    .andExpect(jsonPath("$.nicknameSetupRequired").value(false));
            MockHttpSession again = (MockHttpSession)callback().getRequest().getSession(false);
            mvc.perform(get("/api/me").session(again))
                    .andExpect(jsonPath("$.memberId").value(current))
                    .andExpect(jsonPath("$.nickname").value("새 닉네임"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_oauth_accounts",Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM members WHERE login_id LIKE 'kakao_%'",Integer.class)).isEqualTo(2);
        } finally {
            jdbc.update("DELETE FROM purchase_requests WHERE product_id=998882");
            jdbc.update("DELETE FROM products WHERE id IN (998881,998882)");
        }
    }

    @Test
    void concurrentRejoinCreatesOnlyOneNewMember() throws Exception {
        callback();
        long previous=jdbc.queryForObject("SELECT member_id FROM member_oauth_accounts",Long.class);
        jdbc.update("UPDATE members SET status='WITHDRAWN' WHERE id=?",previous);
        var start=new java.util.concurrent.CountDownLatch(1);
        var executor=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<String> attempt=() -> {
                start.await();
                return kakaoMembers.resolveLoginId("123456789","재가입 회원");
            };
            var first=executor.submit(attempt);
            var second=executor.submit(attempt);
            start.countDown();
            assertThat(first.get(10,java.util.concurrent.TimeUnit.SECONDS))
                    .isEqualTo(second.get(10,java.util.concurrent.TimeUnit.SECONDS));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM members WHERE login_id LIKE 'kakao_%'",Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT member_id FROM member_oauth_accounts",Long.class)).isNotEqualTo(previous);
        } finally { executor.shutdownNow(); }
    }

    @Test
    void restrictedWithdrawnAccountCannotEvadeRestrictionByRejoining() throws Exception {
        callback();
        jdbc.update("UPDATE members SET status='WITHDRAWN',trading_restricted=TRUE WHERE login_id LIKE 'kakao_%'");
        MvcResult result=callback();
        assertThat(result.getResponse().getRedirectedUrl()).endsWith("/#/login?kakao=failed");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM members WHERE login_id LIKE 'kakao_%'",Integer.class)).isEqualTo(1);
    }

    @Test
    void nicknameSetupIsRequiredOnceAndPreservedAcrossKakaoLogins() throws Exception {
        MvcResult login = callback();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/api/me").session(session))
                .andExpect(jsonPath("$.nicknameSetupRequired").value(true));
        mvc.perform(patch("/api/me").session(session).with(csrf())
                        .contentType("application/json").content("{\"nickname\":\"   \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/me").session(session))
                .andExpect(jsonPath("$.nicknameSetupRequired").value(true));
        mvc.perform(patch("/api/me").session(session).with(csrf())
                        .contentType("application/json").content("{\"nickname\":\"여행하는 기언\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("여행하는 기언"))
                .andExpect(jsonPath("$.nicknameSetupRequired").value(false));
        MvcResult next = callback();
        mvc.perform(get("/api/me").session((MockHttpSession) next.getRequest().getSession(false)))
                .andExpect(jsonPath("$.nickname").value("여행하는 기언"))
                .andExpect(jsonPath("$.nicknameSetupRequired").value(false));
    }

    @Test
    void localAccountWithKakaoPrefixKeepsLocalProfileAndPasswordControls() throws Exception {
        jdbc.update("INSERT INTO members (login_id, password_hash, email, nickname, created_at) VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)",
                "kakao_local_profile", passwords.encode("password123"), "profile@tripit.example", "Local member");
        mvc.perform(get("/api/me").with(
                org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("kakao_local_profile")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loginProvider").value("LOCAL"))
                .andExpect(jsonPath("$.nicknameSetupRequired").value(false))
                .andExpect(jsonPath("$.passwordChangeAllowed").value(true))
                .andExpect(jsonPath("$.loginId").value("kakao_local_profile"));
    }

    @Test
    void missingStateDoesNotCreateMember() throws Exception {
        mvc.perform(get("/login/oauth2/code/kakao").param("code", "test-code"))
                .andExpect(redirectedUrl("http://localhost:5173/#/login?kakao=failed"));
        assertThat(tokenRequest.get()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_oauth_accounts", Integer.class)).isZero();
    }

    @Test
    void invalidStateDoesNotExchangeCodeOrCreateSession() throws Exception {
        MvcResult start = mvc.perform(get("/oauth2/authorization/kakao")).andReturn();
        MockHttpSession session = (MockHttpSession) start.getRequest().getSession(false);
        mvc.perform(get("/login/oauth2/code/kakao").param("code", "test-code").param("state", "incorrect")
                        .session(session))
                .andExpect(redirectedUrl("http://localhost:5173/#/login?kakao=failed"));
        mvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());
        assertThat(tokenRequest.get()).isNull();
    }

    @Test
    void invalidProviderIdDoesNotCreateMember() throws Exception {
        profile.set("{\"id\":\"invalid\"}");
        assertThat(callback().getResponse().getRedirectedUrl()).isEqualTo("http://localhost:5173/#/login?kakao=failed");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_oauth_accounts", Integer.class)).isZero();
    }

    @Test
    void missingNicknameUsesFallbackAndDoesNotLinkLocalMember() throws Exception {
        jdbc.update("INSERT INTO members (login_id, password_hash, email, nickname, created_at) VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)",
                "local-kakao-test", passwords.encode("password123"), "local@tripit.example", "카카오 회원");
        profile.set("{\"id\":123456789}");
        MvcResult result = callback();
        mvc.perform(get("/api/me").session((MockHttpSession) result.getRequest().getSession(false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value("카카오 회원"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM members WHERE nickname = '카카오 회원'", Integer.class)).isEqualTo(2);
        mvc.perform(post("/api/login").with(csrf()).param("loginId", "local-kakao-test").param("password", "password123"))
                .andExpect(status().isNoContent());
    }
    private MockHttpSession reauthenticate(MockHttpSession session) throws Exception {
        mvc.perform(post("/api/me/withdrawal/kakao/reauth").session(session).with(csrf()))
                .andExpect(status().isOk());
        MvcResult start = mvc.perform(get("/oauth2/authorization/kakao").session(session))
                .andExpect(status().is3xxRedirection()).andReturn();
        String uri = start.getResponse().getRedirectedUrl();
        assertThat(uri).contains("prompt=login");
        String state = Arrays.stream(URI.create(uri).getRawQuery().split("&"))
                .filter(v -> v.startsWith("state=")).map(v -> URLDecoder.decode(v.substring(6), StandardCharsets.UTF_8)).findFirst().orElseThrow();
        MvcResult result = mvc.perform(get("/login/oauth2/code/kakao").session(session)
                        .param("code", "reauth-code").param("state", state))
                .andExpect(redirectedUrl("http://localhost:5173/#/my/profile/withdrawal")).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
    private MockHttpSession kakaoSession() throws Exception {
        return (MockHttpSession) callback().getRequest().getSession(false);
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder withdrawal(MockHttpSession session, boolean consent) {
        return post("/api/me/withdrawal/kakao").session(session).with(csrf())
                .contentType("application/json").content("{\"confirmListingClosure\":" + consent + "}");
    }
    @Test
    void withdrawalRequiresCsrfAndFreshVerificationThenUnlinksAndLogsOut() throws Exception {
        MockHttpSession session = kakaoSession();
        mvc.perform(post("/api/me/withdrawal/kakao/reauth").session(session)).andExpect(status().isForbidden());
        mvc.perform(withdrawal(session, true)).andExpect(status().isForbidden());
        assertThat(unlinkCalls.get()).isZero();
        session = reauthenticate(session);
        mvc.perform(get("/api/me/withdrawal/kakao/verification").session(session))
                .andExpect(jsonPath("$.verified").value(true));
        mvc.perform(post("/api/me/withdrawal/kakao").session(session)
                .contentType("application/json").content("{}")) .andExpect(status().isForbidden());
        assertThat(unlinkCalls.get()).isZero();
        mvc.perform(withdrawal(session, true)).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        assertThat(unlinkCalls.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM members WHERE login_id LIKE 'kakao_%'", String.class)).isEqualTo("WITHDRAWN");
        MvcResult rejoined = callback();
        mvc.perform(get("/api/me").session((MockHttpSession) rejoined.getRequest().getSession(false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nicknameSetupRequired").value(true));
    }
    @Test
    void providerFailureRollsBackWithdrawalAndRequiresNewVerification() throws Exception {
        MockHttpSession session = reauthenticate(kakaoSession());
        unlinkStatus.set(500);
        mvc.perform(withdrawal(session, true)).andExpect(status().isBadGateway());
        assertThat(jdbc.queryForObject("SELECT status FROM members WHERE login_id LIKE 'kakao_%'", String.class)).isEqualTo("ACTIVE");
        mvc.perform(get("/api/me/withdrawal/kakao/verification").session(session))
                .andExpect(jsonPath("$.verified").value(false));
    }
    @Test
    void cancellationAndExpiredProofCannotWithdraw() throws Exception {
        MockHttpSession session = reauthenticate(kakaoSession());
        final MockHttpSession expiringSession = session;
        String key = java.util.Collections.list(session.getAttributeNames()).stream()
                .filter(k -> expiringSession.getAttribute(k) instanceof KakaoWithdrawalVerification.Proof).findFirst().orElseThrow();
        var proof = (KakaoWithdrawalVerification.Proof) session.getAttribute(key);
        session.setAttribute(key, new KakaoWithdrawalVerification.Proof(proof.loginId(),proof.kakaoId(),proof.token(),java.time.Instant.now().minusSeconds(1)));
        mvc.perform(withdrawal(session, true)).andExpect(status().isForbidden());
        session = reauthenticate(session);
        mvc.perform(post("/api/me/withdrawal/kakao/cancel").session(session).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(withdrawal(session, true)).andExpect(status().isForbidden());
        assertThat(unlinkCalls.get()).isZero();
    }
    @Test
    void differentKakaoAccountCannotVerifyOrCreateNewMember() throws Exception {
        MockHttpSession session = kakaoSession();
        mvc.perform(post("/api/me/withdrawal/kakao/reauth").session(session).with(csrf())).andExpect(status().isOk());
        MvcResult start = mvc.perform(get("/oauth2/authorization/kakao").session(session)).andReturn();
        String state = Arrays.stream(URI.create(start.getResponse().getRedirectedUrl()).getRawQuery().split("&"))
                .filter(v -> v.startsWith("state=")).map(v -> URLDecoder.decode(v.substring(6),StandardCharsets.UTF_8)).findFirst().orElseThrow();
        profile.set("{\"id\":987654321}");
        mvc.perform(get("/login/oauth2/code/kakao").session(session).param("code","different-code").param("state",state))
                .andExpect(redirectedUrl("http://localhost:5173/#/login?kakao=failed"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_oauth_accounts",Integer.class)).isEqualTo(1);
        assertThat(unlinkCalls.get()).isZero();
    }
    @Test
    void listingConsentAndOngoingTradeChecksRunBeforeUnlink() throws Exception {
        MockHttpSession session = reauthenticate(kakaoSession());
        long seller = jdbc.queryForObject("SELECT id FROM members WHERE login_id LIKE 'kakao_%'",Long.class);
        jdbc.update("INSERT INTO products(id,title,type,price,usage_start_at,usage_end_at,capacity,status,sale_ends_at,created_at,seller_id) VALUES(998877,'Withdrawal fixture','STAY',100,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,1,'ON_SALE',DATEADD('DAY',1,CURRENT_TIMESTAMP),CURRENT_TIMESTAMP,?)",seller);
        try {
            mvc.perform(withdrawal(session,false)).andExpect(status().isConflict());
            assertThat(unlinkCalls.get()).isZero();
            jdbc.update("INSERT INTO members(login_id,password_hash,email,nickname,created_at) VALUES('local-kakao-test',?,'withdraw-buyer@tripit.example','Buyer',CURRENT_TIMESTAMP)", passwords.encode("password123"));
            long buyer = jdbc.queryForObject("SELECT id FROM members WHERE login_id='local-kakao-test'",Long.class);
            jdbc.update("INSERT INTO purchase_requests(product_id,buyer_id,seller_id,price_snapshot,status,created_at,updated_at) VALUES(998877,?,?,100,'PAID',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",buyer,seller);
            mvc.perform(withdrawal(session,true)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ONGOING_PURCHASE"));
            assertThat(unlinkCalls.get()).isZero();
            jdbc.update("DELETE FROM purchase_requests WHERE product_id=998877");
            mvc.perform(withdrawal(session,true)).andExpect(status().isNoContent());
            assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id=998877",String.class)).isEqualTo("STOPPED");
        } finally {
            jdbc.update("DELETE FROM purchase_requests WHERE product_id=998877");
            jdbc.update("DELETE FROM products WHERE id=998877");
        }
    }

}
