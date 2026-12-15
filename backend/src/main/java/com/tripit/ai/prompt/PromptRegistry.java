package com.tripit.ai.prompt;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * resources/prompts/{version}.txt 를 읽어 {변수} 자리를 채운다.
 * 버전명은 ai_call_logs.prompt_version, eval_results.prompt_version에 그대로 기록된다.
 */
@Component
public class PromptRegistry {

    private final Map<String, String> templates = new ConcurrentHashMap<>();

    public String render(String version, Map<String, String> variables) {
        String rendered = template(version);
        for (Map.Entry<String, String> var : variables.entrySet()) {
            rendered = rendered.replace("{" + var.getKey() + "}", var.getValue());
        }
        return rendered;
    }

    public String template(String version) {
        if (version == null || !version.matches("[a-z0-9_]+")) {
            throw new IllegalArgumentException("잘못된 프롬프트 버전: " + version);
        }
        return templates.computeIfAbsent(version, PromptRegistry::load);
    }

    private static String load(String version) {
        ClassPathResource resource = new ClassPathResource("prompts/" + version + ".txt");
        if (!resource.exists()) {
            throw new IllegalArgumentException("프롬프트 파일이 없습니다: prompts/" + version + ".txt");
        }
        try (InputStream in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
