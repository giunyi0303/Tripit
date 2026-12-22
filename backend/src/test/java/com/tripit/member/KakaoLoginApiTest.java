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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"KAKAO_LOGIN_CLIENT_ID=", "tripit.product-photo.initial-delay=PT1H"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(KakaoLoginApiTest.ProviderConfig.class)
class KakaoLoginApiTest {
    private static final AtomicReference<String> profile = new AtomicReference<>();
    private static final AtomicReference<String> tokenRequest = new AtomicReference<>();
    private static final HttpServer provider = startProvider();

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;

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
                .andExpect(jsonPath("$.loginId").value(loginId)).andExpect(jsonPath("$.nickname").value("Kakao Test"));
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
    void withdrawnAccountCannotLoginOrBeRecreated() throws Exception {
        callback();
        jdbc.update("UPDATE members SET status = 'WITHDRAWN' WHERE login_id LIKE 'kakao_%'");
        MvcResult result = callback();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("http://localhost:5173/#/login?kakao=failed");
        mvc.perform(get("/api/me").session((MockHttpSession) result.getRequest().getSession(false)))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_oauth_accounts", Integer.class)).isEqualTo(1);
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
}
