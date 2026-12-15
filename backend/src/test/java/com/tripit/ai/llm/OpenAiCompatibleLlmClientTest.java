package com.tripit.ai.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import com.tripit.support.TestFixtures;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class OpenAiCompatibleLlmClientTest {

    private final AtomicReference<String> received = new AtomicReference<>();
    private HttpServer server;
    private int status = 200;
    private String contentType = "application/json";
    private String responseBody = "{\"model\":\"m\",\"choices\":[{\"message\":{\"content\":\"{}\"}}]}";
    private boolean stallInBody;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/chat/completions", exchange -> {
            received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(status, body.length);
            if (stallInBody) {
                // 머리말과 앞부분만 보내고 멈춘다
                exchange.getResponseBody().write(body, 0, 5);
                exchange.getResponseBody().flush();
                try {
                    Thread.sleep(3_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            } else {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private LlmResponse complete(Duration timeout, LlmRequest.Correction correction) {
        return new OpenAiCompatibleLlmClient(new LlmProperties.OpenAi("http://127.0.0.1:" + server.getAddress().getPort(),
                "test-key", "m", true, null, null), TestFixtures.OBJECT_MAPPER)
                .complete(new LlmRequest(LlmTask.PARSE, "규칙", "문장", 100, timeout, true, correction));
    }

    /** 멈춘 응답만 짧게 기다린다. 나머지는 PC가 바빠도 제한 시간에 걸리지 않게 넉넉히 준다. */
    private void assertFails(LlmException.Kind kind) {
        assertThatThrownBy(() -> complete(stallInBody ? Duration.ofMillis(700) : Duration.ofSeconds(3), null))
                .isInstanceOfSatisfying(LlmException.class, e -> assertThat(e.kind()).isEqualTo(kind));
    }

    private JsonNode messages(LlmRequest.Correction correction) {
        complete(Duration.ofSeconds(5), correction);
        return TestFixtures.OBJECT_MAPPER.readTree(received.get()).path("messages");
    }

    @Test
    void 첫_요청은_규칙과_문장만_보낸다() {
        assertThat(messages(null).size()).isEqualTo(2);
    }

    @Test
    void 다시_요청할_때는_이전_답과_틀린_이유를_이어_보낸다() {
        JsonNode messages = messages(new LlmRequest.Correction("이전 답", "틀린 이유"));

        assertThat(messages.size()).isEqualTo(4);
        assertThat(messages.path(1).path("content").asString()).isEqualTo("문장");
        assertThat(messages.path(2).path("role").asString()).isEqualTo("assistant");
        assertThat(messages.path(2).path("content").asString()).isEqualTo("이전 답");
        assertThat(messages.path(3).path("role").asString()).isEqualTo("user");
        assertThat(messages.path(3).path("content").asString()).isEqualTo("틀린 이유");
    }

    @Test
    void HTTP_오류와_빈_응답을_구분한다() {
        status = 429;
        assertFails(LlmException.Kind.HTTP_ERROR);

        status = 200;
        responseBody = "{\"choices\":[]}";
        assertFails(LlmException.Kind.EMPTY_RESPONSE);
    }

    @Test
    void 응답이_JSON이_아니어도_LlmException이다() {
        responseBody = "{\"choices\": [";
        assertFails(LlmException.Kind.INVALID_RESPONSE);

        contentType = "text/html";
        responseBody = "<html>점검 중입니다</html>";
        assertFails(LlmException.Kind.INVALID_RESPONSE);
    }

    @Test
    void 본문을_받다가_멈춰도_제한_시간_안에_끝낸다() {
        stallInBody = true;
        long started = System.nanoTime();
        assertFails(LlmException.Kind.TIMEOUT);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void 연결할_수_없으면_NETWORK_ERROR다() {
        server.stop(0);
        assertFails(LlmException.Kind.NETWORK_ERROR);
    }
}
