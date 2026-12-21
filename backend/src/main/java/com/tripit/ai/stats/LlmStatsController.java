package com.tripit.ai.stats;

import com.tripit.course.SearchReport;
import com.tripit.course.SearchReportStore;
import com.tripit.course.alert.CourseAlertService;
import com.tripit.course.alert.CourseAlertStats;
import com.tripit.course.engine.EngineStats;
import com.tripit.course.engine.PruneReason;
import java.security.Principal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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
    private final CourseAlertService courseAlertService;
    private final SearchReportStore searchReports;
    private final Set<String> devLoginIds;

    public LlmStatsController(LlmStatsService service, CourseAlertService courseAlertService,
                              SearchReportStore searchReports, @Value("${tripit.dev.login-ids:}") String devLoginIds) {
        this.service = service;
        this.courseAlertService = courseAlertService;
        this.searchReports = searchReports;
        this.devLoginIds = Arrays.stream(devLoginIds.split(",")).map(String::trim).filter(id -> !id.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** @param days 최근 며칠. 0이면 전체 */
    @GetMapping("/api/dev/llm-stats")
    public LlmStats stats(@RequestParam(name = "days", defaultValue = "7") int days,
                          @RequestParam(name = "includeMock", defaultValue = "false") boolean includeMock,
                          Principal principal) {
        checkAccess(principal, days);
        return service.stats(days, includeMock);
    }

    /** 코스 알림 지표: 조건 하나를 확인하는 데 걸린 시간, 알림을 눌러 본 비율 */
    @GetMapping("/api/dev/course-alert-stats")
    public CourseAlertStats courseAlertStats(@RequestParam(name = "days", defaultValue = "7") int days, Principal principal) {
        checkAccess(principal, days);
        return courseAlertService.stats(days);
    }

    /** 추천 화면이 "탐색 과정 보기"를 보여줄지 정한다. 로그인한 회원 누구나 부를 수 있다. */
    @GetMapping("/api/dev/access")
    public Map<String, Boolean> access(Principal principal) {
        return Map.of("dev", principal != null && devLoginIds.contains(principal.getName()));
    }

    public record Rejected(String reason, String label, long count) {
    }

    /**
     * @param possibleCombinations 매물을 넣거나 빼는 모든 경우의 수 (여행마다 2^매물 수 - 1을 더한 값)
     * @param validCombinations 제약을 모두 지켜 점수를 매긴 조합 수
     */
    public record StepView(String relaxation, List<String> regions, int candidates, int trips, int usable,
                           double possibleCombinations, long validCombinations, long rejectedTotal, List<Rejected> rejected,
                           boolean truncated, int courses, long filterMs, long engineMs) {
    }

    public record SearchView(String requestId, boolean cacheHit, boolean random, int onSaleProducts, List<StepView> steps,
                             int keptCourses, int verifyRejected, int selected, long verifyMs, long totalMs) {
    }

    /** 추천 한 번의 탐색 과정 (최근 200건). LLM은 부르지 않는다. */
    @GetMapping("/api/dev/search-report")
    public SearchView searchReport(@RequestParam("requestId") String requestId, Principal principal) {
        checkAccess(principal, 0);
        SearchReport report = searchReports.find(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "탐색 기록이 없습니다. 다시 추천받아 주세요."));
        List<StepView> steps = report.steps().stream().map(step -> {
            EngineStats e = step.engine();
            List<Rejected> rejected = Arrays.stream(PruneReason.values())
                    .map(reason -> new Rejected(reason.name(), reason.label(), e.rejected().get(reason))).toList();
            return new StepView(step.relaxation(), step.regions(), step.candidates(), step.trips(), e.usable(),
                    e.possibleCombinations(), e.validCombinations(), e.rejectedTotal(), rejected, e.truncated(),
                    step.courses(), step.filterMs(), step.engineMs());
        }).toList();
        return new SearchView(report.requestId(), report.cacheHit(), report.random(), report.onSaleProducts(), steps,
                report.keptCourses(), report.verifyRejected(), report.selected(), report.verifyMs(), report.totalMs());
    }

    private void checkAccess(Principal principal, int days) {
        if (principal == null || !devLoginIds.contains(principal.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "개발자만 볼 수 있습니다.");
        }
        if (days < 0 || days > 365) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "days는 0~365입니다.");
        }
    }
}
