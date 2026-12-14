package com.tripit.eval;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 변환 정확도, 추천 품질, 전체 흐름을 재고 종료한다. 실제 LLM을 호출하므로 테스트에 넣지 않고 직접 실행한다.
 * <pre>
 * ./gradlew bootRun --args='--spring.profiles.active=mysql,eval'
 * </pre>
 * 결과는 build/eval의 텍스트 파일에, 문장 변환 결과는 eval_cases와 eval_results에도 남긴다.
 */
@Slf4j
@Component
@Profile("eval")
public class EvalRunner implements ApplicationRunner {

    private static final long SEED = 7;
    private static final double FAILURE_RATE = 0.3;

    private final ParseEvaluator parseEvaluator;
    private final QualityEvaluator qualityEvaluator;
    private final FlowEvaluator flowEvaluator;
    private final EvalMapper mapper;
    private final ObjectMapper objectMapper;
    private final ApplicationContext context;
    private final Clock clock;
    private final List<String> targets;
    private final List<String> versions;
    private final int scenarios;
    private final Resource casesFile;

    public EvalRunner(ParseEvaluator parseEvaluator, QualityEvaluator qualityEvaluator, FlowEvaluator flowEvaluator,
                      EvalMapper mapper, ObjectMapper objectMapper, ApplicationContext context, Clock clock,
                      @Value("${tripit.eval.targets:parse,quality,flow}") List<String> targets,
                      @Value("${tripit.eval.versions:rule,parse_v1,parse_v2}") List<String> versions,
                      @Value("${tripit.eval.scenarios:100}") int scenarios,
                      @Value("${tripit.eval.cases:classpath:eval/parse_cases.jsonl}") Resource casesFile) {
        this.parseEvaluator = parseEvaluator;
        this.qualityEvaluator = qualityEvaluator;
        this.flowEvaluator = flowEvaluator;
        this.mapper = mapper;
        this.objectMapper = objectMapper;
        this.context = context;
        this.clock = clock;
        this.targets = targets;
        this.versions = versions;
        this.scenarios = scenarios;
        this.casesFile = casesFile;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        LocalDateTime startedAt = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        List<EvalCase> cases = EvalCase.load(casesFile, objectMapper);
        List<String> regions = mapper.findRegionsOnSale(startedAt);
        if (regions.isEmpty()) {
            throw new IllegalStateException("판매 중인 매물이 없습니다. db/mysql-course-seed.sql을 먼저 실행하세요.");
        }
        StringBuilder out = new StringBuilder();
        if (targets.contains("parse")) {
            for (String version : versions) {
                ParseReport report = parseEvaluator.run(version, cases);
                save(report, startedAt);
                out.append(report.toTable()).append('\n');
            }
        }
        if (targets.contains("quality")) {
            out.append(qualityEvaluator.run(scenarios, SEED, regions).toTable()).append('\n');
        }
        if (targets.contains("flow")) {
            out.append(flowEvaluator.run(0, SEED, cases).toTable()).append('\n');
            out.append(flowEvaluator.run(FAILURE_RATE, SEED, cases).toTable()).append('\n');
        }
        Path file = Path.of("build", "eval",
                LocalDateTime.now(clock).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out);
        log.info("평가 결과 {}\n{}", file.toAbsolutePath(), out);
        System.exit(SpringApplication.exit(context, () -> 0));
    }

    private void save(ParseReport report, LocalDateTime startedAt) {
        for (ParseReport.CaseResult r : report.results()) {
            EvalCase c = r.evalCase();
            Map<String, Object> expected = new LinkedHashMap<>();
            expected.put("baseDate", c.baseDate());
            expected.put("conditions", c.expected());
            String expectedJson = objectMapper.writeValueAsString(expected);
            mapper.insertCaseIfAbsent(c.sentence(), expectedJson, c.ambiguous(), c.source());
            // 실패한 결과는 JSON null로 남긴다
            mapper.insertResult(c.sentence(), expectedJson, report.version(), objectMapper.writeValueAsString(r.actual()),
                    r.correctFields(), ParseReport.fieldCount(), startedAt);
        }
    }
}
