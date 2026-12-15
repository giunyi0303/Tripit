package com.tripit.ai.stats;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "tripit.dev.login-ids=devuser, other")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LlmStatsApiTest {

    @Autowired
    MockMvc mvc;

    @Test
    void 설정한_아이디만_볼_수_있다() throws Exception {
        mvc.perform(get("/api/dev/llm-stats")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/dev/llm-stats").with(user("buyer"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/dev/llm-stats").param("days", "0").with(user("devuser")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(0))
                .andExpect(jsonPath("$.summary.calls").isNumber())
                .andExpect(jsonPath("$.byVersion").isArray());
        mvc.perform(get("/api/dev/llm-stats").param("days", "400").with(user("other"))).andExpect(status().isBadRequest());
    }
}
