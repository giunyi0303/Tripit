package com.tripit.ai.llm;

import tools.jackson.databind.ObjectMapper;
import com.tripit.ai.parse.RuleConditionEditor;
import com.tripit.ai.parse.RuleConditionParser;
import java.time.Clock;
import java.util.Random;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class LlmConfig {

    @Bean
    public LlmClient llmClient(LlmProperties props, ObjectMapper objectMapper, RuleConditionParser ruleParser,
                               RuleConditionEditor ruleEditor, Clock clock) {
        LlmClient client = switch (props.provider()) {
            case "openai" -> new OpenAiCompatibleLlmClient(props.openai(), objectMapper);
            case "mock" -> new MockLlmClient(ruleParser, ruleEditor, objectMapper, clock, props.mock(), new Random());
            default -> throw new IllegalStateException("지원하지 않는 tripit.llm.provider: " + props.provider());
        };
        log.info("LLM provider={} model={}", props.provider(),
                "openai".equals(props.provider()) ? props.openai().model() : MockLlmClient.MODEL);

        double failureRate = props.faultInjection().failureRate();
        if (failureRate > 0) {
            log.warn("LLM 장애 주입 켜짐: failureRate={} modes={}", failureRate, props.faultInjection().modes());
            return new FaultInjectingLlmClient(client, props.faultInjection(), new Random());
        }
        return client;
    }
}
