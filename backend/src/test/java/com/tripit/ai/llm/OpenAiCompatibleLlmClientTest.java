package com.tripit.ai.llm;

import static org.assertj.core.api.Assertions.assertThat;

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

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/chat/completions", exchange -> {
            received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"model\":\"m\",\"choices\":[{\"message\":{\"content\":\"{}\"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private JsonNode messages(LlmRequest.Correction correction) {
        new OpenAiCompatibleLlmClient(new LlmProperties.OpenAi("http://127.0.0.1:" + server.getAddress().getPort(),
                "test-key", "m", true, null, null), TestFixtures.OBJECT_MAPPER)
                .complete(new LlmRequest(LlmTask.PARSE, "규칙", "문장", 100, Duration.ofSeconds(5), true, correction));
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
}
