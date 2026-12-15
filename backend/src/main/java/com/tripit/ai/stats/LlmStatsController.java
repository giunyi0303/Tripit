package com.tripit.ai.stats;

import java.security.Principal;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 발표·시연용 LLM 지표. tripit.dev.login-ids(.env의 TRIPIT_DEV_IDS)에 적은 아이디로 로그인해야 볼 수 있다.
 * 비어 있으면 아무도 볼 수 없다.
 */
@RestController
public class LlmStatsController {

    private final LlmStatsService service;
    private final Set<String> devLoginIds;

    public LlmStatsController(LlmStatsService service, @Value("${tripit.dev.login-ids:}") String devLoginIds) {
        this.service = service;
        this.devLoginIds = Arrays.stream(devLoginIds.split(",")).map(String::trim).filter(id -> !id.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** @param days 최근 며칠. 0이면 전체 */
    @GetMapping("/api/dev/llm-stats")
    public LlmStats stats(@RequestParam(name = "days", defaultValue = "7") int days,
                          @RequestParam(name = "includeMock", defaultValue = "false") boolean includeMock,
                          Principal principal) {
        if (principal == null || !devLoginIds.contains(principal.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "개발자만 볼 수 있습니다.");
        }
        if (days < 0 || days > 365) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "days는 0~365입니다.");
        }
        return service.stats(days, includeMock);
    }
}
