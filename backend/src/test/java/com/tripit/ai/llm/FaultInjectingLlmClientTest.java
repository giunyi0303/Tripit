package com.tripit.ai.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class FaultInjectingLlmClientTest {

    private static final LlmRequest REQUEST = new LlmRequest(LlmTask.PARSE, "system", "user", 100, Duration.ofSeconds(3), true);
    private static final LlmClient ALWAYS_OK = r -> new LlmResponse("{}", "m", 1, 1, 1);

    @Test
    void 실패율_0이면_그대로_통과() {
        LlmClient client = new FaultInjectingLlmClient(ALWAYS_OK, new LlmProperties.FaultInjection(0.0, null), new Random(1));

        for (int i = 0; i < 100; i++) {
            assertThat(client.complete(REQUEST).content()).isEqualTo("{}");
        }
    }

    @Test
    void 실패율만큼_실패를_섞는다() {
        LlmClient client = new FaultInjectingLlmClient(ALWAYS_OK, new LlmProperties.FaultInjection(0.3, null), new Random(7));
        int failures = 0;
        for (int i = 0; i < 2000; i++) {
            try {
                if (!client.complete(REQUEST).content().equals("{}")) {
                    failures++;
                }
            } catch (LlmException e) {
                failures++;
            }
        }
        assertThat(failures / 2000.0).isBetween(0.27, 0.33);
    }

    @Test
    void 지정한_모드로만_실패한다() {
        LlmClient client = new FaultInjectingLlmClient(ALWAYS_OK,
                new LlmProperties.FaultInjection(1.0, List.of(LlmProperties.FaultMode.TIMEOUT)), new Random(1));

        assertThatThrownBy(() -> client.complete(REQUEST))
                .isInstanceOfSatisfying(LlmException.class, e -> assertThat(e.kind()).isEqualTo(LlmException.Kind.TIMEOUT));
    }
}
