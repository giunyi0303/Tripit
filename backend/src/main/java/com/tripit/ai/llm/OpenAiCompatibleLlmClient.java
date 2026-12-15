package com.tripit.ai.llm;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * OpenAI 호환 Chat Completions API 클라이언트 (POST {baseUrl}/chat/completions).
 * SSAFY에서 받는 키가 이 형식이면 base-url, api-key, model만 설정하면 된다.
 */
public class OpenAiCompatibleLlmClient implements LlmClient {

    private final LlmProperties.OpenAi props;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    /** 타임아웃이 요청 종류마다 달라서(조건 변환 6초, 추천 이유 5초) 타임아웃별로 RestClient를 만들어 둔다. */
    private final Map<Duration, RestClient> clientsByTimeout = new ConcurrentHashMap<>();

    public OpenAiCompatibleLlmClient(LlmProperties.OpenAi props, ObjectMapper objectMapper) {
        if (isBlank(props.baseUrl()) || isBlank(props.apiKey()) || isBlank(props.model())) {
            throw new IllegalStateException(
                    "tripit.llm.provider=openai 이면 LLM_BASE_URL, LLM_API_KEY, LLM_MODEL 환경변수가 모두 필요합니다.");
        }
        this.props = props;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(props.connectTimeout())
                .proxy(ProxySelector.getDefault())
                .build();
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        long started = System.nanoTime();
        try {
            JsonNode body = restClient(request.timeout()).post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(buildBody(request))
                    .retrieve()
                    .body(JsonNode.class);
            long latency = elapsedMs(started);
            return toResponse(body, latency);
        } catch (RestClientResponseException e) {
            throw new LlmException(LlmException.Kind.HTTP_ERROR,
                    "HTTP " + e.getStatusCode().value() + ": " + abbreviate(e.getResponseBodyAsString()),
                    elapsedMs(started), e);
        } catch (ResourceAccessException e) {
            LlmException.Kind kind = hasCause(e, HttpTimeoutException.class)
                    ? LlmException.Kind.TIMEOUT : LlmException.Kind.NETWORK_ERROR;
            throw new LlmException(kind, e.getMessage(), elapsedMs(started), e);
        } catch (RestClientException e) {
            // 200으로 왔지만 JSON이 아니거나, 본문을 받다가 제한 시간이 지난 경우
            long latency = elapsedMs(started);
            throw new LlmException(latency >= request.timeout().toMillis()
                    ? LlmException.Kind.TIMEOUT : LlmException.Kind.INVALID_RESPONSE, e.getMessage(), latency, e);
        }
    }

    private RestClient restClient(Duration timeout) {
        return clientsByTimeout.computeIfAbsent(timeout, t -> {
            JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
            factory.setReadTimeout(t);
            return RestClient.builder()
                    .baseUrl(stripTrailingSlash(props.baseUrl()))
                    .defaultHeader("Authorization", "Bearer " + props.apiKey())
                    .requestFactory(factory)
                    .build();
        });
    }

    private ObjectNode buildBody(LlmRequest request) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", props.model());
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", request.systemPrompt());
        messages.addObject().put("role", "user").put("content", request.userMessage());
        if (request.correction() != null) {
            messages.addObject().put("role", "assistant").put("content", request.correction().previousOutput());
            messages.addObject().put("role", "user").put("content", request.correction().feedback());
        }
        body.put(props.maxTokensParam(), request.maxOutputTokens());
        if (request.jsonMode() && props.jsonMode()) {
            body.putObject("response_format").put("type", "json_object");
        }
        return body;
    }

    private LlmResponse toResponse(JsonNode body, long latency) {
        String content = body == null ? null : body.path("choices").path(0).path("message").path("content").asString(null);
        if (content == null || content.isBlank()) {
            throw new LlmException(LlmException.Kind.EMPTY_RESPONSE, "응답 content가 비어 있음", latency);
        }
        JsonNode usage = body.path("usage");
        return new LlmResponse(
                content,
                body.path("model").asString(props.model()),
                usage.path("prompt_tokens").asInt(0),
                usage.path("completion_tokens").asInt(0),
                latency);
    }

    private static boolean hasCause(Throwable e, Class<? extends Throwable> type) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }

    private static long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }
}
