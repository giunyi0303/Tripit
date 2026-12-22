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
    private static final int RETRY_REPEAT = 3;
    /** 지금 쓰는 버전과, 금액 계산을 서버로 옮긴 버전 */
    private static final List<String> CALC_VERSIONS = List.of("rule", "parse_v3", "parse_v5");
    /** parse_v2는 이전 조건을 넘기지 않던 방식이다. */
    private static final List<String> EDIT_VERSIONS = List.of("parse_v2", "rule", "parse_edit_v1");

    private final ParseEvaluator parseEvaluator;
    private final QualityEvaluator qualityEvaluator;
    private final UrgencyEvaluator urgencyEvaluator;
    private final StyleEvaluator styleEvaluator;
    private final PreferenceEvaluator preferenceEvaluator;
    private final WishEvaluator wishEvaluator;
    private final FlowEvaluator flowEvaluator;
    private final PurposeEvaluator purposeEvaluator;
    private final RetryEvaluator retryEvaluator;
    private final StrategyEvaluator strategyEvaluator;
    private final CalcEvaluator calcEvaluator;
    private final EvalMapper mapper;
    private final ObjectMapper objectMapper;
    private final ApplicationContext context;
    private final Clock clock;
    private final List<String> targets;
    private final List<String> versions;
    private final int scenarios;
    private final Resource casesFile;
    private final Resource retryCasesFile;
    private final Resource newCasesFile;
    private final Resource editCasesFile;
    private final Resource wishCasesFile;
    private final List<String> wishVersions;
    private final Resource calcCasesFile;
    private final int calcRepeat;

    public EvalRunner(ParseEvaluator parseEvaluator, QualityEvaluator qualityEvaluator, UrgencyEvaluator urgencyEvaluator,
                      StyleEvaluator styleEvaluator, PreferenceEvaluator preferenceEvaluator, WishEvaluator wishEvaluator, FlowEvaluator flowEvaluator,
                      PurposeEvaluator purposeEvaluator,
                      RetryEvaluator retryEvaluator, StrategyEvaluator strategyEvaluator, CalcEvaluator calcEvaluator, EvalMapper mapper, ObjectMapper objectMapper, ApplicationContext context, Clock clock,
                      @Value("${tripit.eval.targets:parse,edit,retry,quality,flow}") List<String> targets,
                      @Value("${tripit.eval.versions:rule,parse_v1,parse_v2}") List<String> versions,
                      @Value("${tripit.eval.scenarios:100}") int scenarios,
                      @Value("${tripit.eval.cases:classpath:eval/parse_cases.jsonl}") Resource casesFile,
                      @Value("${tripit.eval.retry-cases:classpath:eval/retry_cases.jsonl}") Resource retryCasesFile,
                      @Value("${tripit.eval.new-cases:classpath:eval/strategy_cases.jsonl}") Resource newCasesFile,
                      @Value("${tripit.eval.edit-cases:classpath:eval/edit_cases.jsonl}") Resource editCasesFile,
                      @Value("${tripit.eval.wish-cases:classpath:eval/wish_cases.jsonl}") Resource wishCasesFile,
                      @Value("${tripit.eval.wish-versions:rule,parse_v3,parse_v4}") List<String> wishVersions,
                      @Value("${tripit.eval.calc-cases:classpath:eval/calc_cases.jsonl}") Resource calcCasesFile,
                      @Value("${tripit.eval.calc-repeat:1}") int calcRepeat) {
        this.parseEvaluator = parseEvaluator;
        this.qualityEvaluator = qualityEvaluator;
        this.urgencyEvaluator = urgencyEvaluator;
        this.styleEvaluator = styleEvaluator;
        this.preferenceEvaluator = preferenceEvaluator;
        this.wishEvaluator = wishEvaluator;
        this.flowEvaluator = flowEvaluator;
        this.purposeEvaluator = purposeEvaluator;
        this.retryEvaluator = retryEvaluator;
        this.strategyEvaluator = strategyEvaluator;
        this.calcEvaluator = calcEvaluator;
        this.mapper = mapper;
        this.objectMapper = objectMapper;
        this.context = context;
        this.clock = clock;
        this.targets = targets;
        this.versions = versions;
        this.scenarios = scenarios;
        this.casesFile = casesFile;
        this.retryCasesFile = retryCasesFile;
        this.newCasesFile = newCasesFile;
        this.editCasesFile = editCasesFile;
        this.wishCasesFile = wishCasesFile;
        this.wishVersions = wishVersions;
        this.calcCasesFile = calcCasesFile;
        this.calcRepeat = calcRepeat;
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
        if (targets.contains("edit")) {
            List<EvalCase> editCases = EvalCase.load(editCasesFile, objectMapper);
            for (String version : EDIT_VERSIONS) {
                ParseReport report = parseEvaluator.run(version, editCases);
                save(report, startedAt);
                out.append("이어서 고치기 ").append(report.toTable()).append('\n');
            }
        }
        if (targets.contains("retry")) {
            List<EvalCase> outOfRange = EvalCase.load(retryCasesFile, objectMapper);
            List<EvalCase> newCases = EvalCase.load(newCasesFile, objectMapper);
            for (RetryEvaluator.Report report : List.of(
                    retryEvaluator.run("평소 문장", cases, false, 1),
                    retryEvaluator.run("규칙을 확정한 뒤 쓴 문장", newCases, false, 1),
                    retryEvaluator.run("허용 범위를 벗어난 문장", outOfRange, false, RETRY_REPEAT),
                    retryEvaluator.run("첫 답을 일부러 망가뜨림", cases, true, 1))) {
                out.append(report.toTable());
                strategyEvaluator.run(report.outcomes()).forEach(out::append);
                out.append('\n');
            }
        }
        if (targets.contains("wish")) {
            List<WishEvaluator.WishCase> wishCases = WishEvaluator.WishCase.load(wishCasesFile, objectMapper);
            out.append(wishEvaluator.run(wishVersions, wishCases).toTable()).append('\n');
        }
        if (targets.contains("calc")) {
            List<EvalCase> calcCases = EvalCase.load(calcCasesFile, objectMapper);
            out.append(calcEvaluator.run(CALC_VERSIONS, calcCases, calcRepeat).toTable()).append('\n');
        }
        if (targets.contains("quality")) {
            out.append(qualityEvaluator.run(scenarios, SEED, regions).toTable()).append('\n');
        }
        if (targets.contains("urgency")) {
            out.append(urgencyEvaluator.run(scenarios, SEED, regions).toTable()).append('\n');
        }
        if (targets.contains("style")) {
            out.append(styleEvaluator.run(scenarios, SEED, regions).toTable()).append('\n');
        }
        if (targets.contains("preference")) {
            out.append(preferenceEvaluator.run(scenarios, SEED, regions).toTable()).append('\n');
        }
        if (targets.contains("purpose")) {
            out.append(purposeEvaluator.run(scenarios, SEED, regions)).append('\n');
        }
        if (targets.contains("reason")) {
            out.append(flowEvaluator.runReasons(scenarios, cases)).append('\n');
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
            if (c.previous() != null) {
                expected.put("previousConditions", c.previous());
            }
            expected.put("conditions", c.expected());
            String expectedJson = objectMapper.writeValueAsString(expected);
            mapper.insertCaseIfAbsent(c.sentence(), expectedJson, c.ambiguous(), c.source());
            // 실패한 결과는 JSON null로 남긴다
            mapper.insertResult(c.sentence(), expectedJson, report.version(), objectMapper.writeValueAsString(r.actual()),
                    r.correctFields(), ParseReport.fieldCount(), startedAt);
        }
    }
}
