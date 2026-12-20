package com.tripit.course;

import com.tripit.ai.parse.ConditionValidator;
import com.tripit.common.error.InvalidRequestException;
import com.tripit.common.error.NotFoundException;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.condition.ProductType;
import com.tripit.course.cache.CachedRecommendation;
import com.tripit.course.cache.RecommendResultStore;
import com.tripit.course.cache.RecommendSession;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.CourseItemDto;
import com.tripit.course.dto.FillerDto;
import com.tripit.course.dto.RecommendResponse;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseCandidate;
import com.tripit.course.engine.CourseScorer;
import com.tripit.course.engine.CoursePurpose;
import com.tripit.course.engine.CourseSelector;
import com.tripit.course.engine.EngineInput;
import com.tripit.course.engine.EngineResult;
import com.tripit.course.engine.EngineStats;
import com.tripit.course.filler.ScheduleFiller;
import com.tripit.course.product.Product;
import com.tripit.course.travel.ScheduleTravel;
import com.tripit.course.travel.TravelTimeVerifier;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * POST /api/courses/recommend 흐름 조율 (노션 2장).
 * <pre>
 * 조건 캐시 조회
 *  → 후보 필터 → 조합 엔진 → (후보 없으면 조건 완화)
 *  → 이동시간 검증 (다양성 선택 + 카카오모빌리티, 맞지 않는 코스는 다음 후보로 교체)
 *  → 빈 일정 채우기 (TourAPI)
 *  → 응답, 조건 캐시와 requestId 세션 저장
 * </pre>
 * 외부 호출이 실패해도 대체 동작으로 응답한다 (NF-04). 대체 동작을 쓴 결과는 조건 캐시에 넣지 않는다.
 */
@Slf4j
@Service
public class CourseRecommendService {

    public static final String NEXT_ACTION_WANTED_POST = "WRITE_WANTED_POST";
    private static final int RANDOM_PER_TRIP = 5;
    private static final int RANDOM_POOL = 20;
    /** 꼭 할 활동의 매물이 후보 제한에 잘렸을 때 더 넣는 개수 */
    private static final int REQUIRED_EXTRA = 5;
    private static final DateTimeFormatter REQUEST_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final CandidateFilter candidateFilter;
    private final CombinationEngine engine;
    private final TravelTimeVerifier verifier;
    private final ScheduleFiller filler;
    private final ScheduleTravel scheduleTravel;
    private final ConditionValidator conditionValidator;
    private final PreferenceTagRegistry preferenceTags;
    private final RecommendResultStore store;
    private final CourseProperties props;
    private final Clock clock;
    private final SearchReportStore reports;
    private final Map<String, CombinationEngine> paceEngines = new ConcurrentHashMap<>();

    public CourseRecommendService(CandidateFilter candidateFilter, CombinationEngine engine,
                                  TravelTimeVerifier verifier, ScheduleFiller filler, ScheduleTravel scheduleTravel,
                                  ConditionValidator conditionValidator, PreferenceTagRegistry preferenceTags,
                                  RecommendResultStore store, CourseProperties props, Clock clock,
                                  SearchReportStore reports) {
        this.candidateFilter = candidateFilter;
        this.engine = engine;
        this.verifier = verifier;
        this.filler = filler;
        this.scheduleTravel = scheduleTravel;
        this.conditionValidator = conditionValidator;
        this.preferenceTags = preferenceTags;
        this.store = store;
        this.props = props;
        this.clock = clock;
        this.reports = reports;
    }

    public RecommendResponse recommend(CourseConditions conditions) {
        return recommend(conditions, null, null);
    }

    /**
     * 정하지 않은 조건은 빼고 찾는다. 아무것도 정하지 않았으면 매번 다른 코스를 무작위로 고른다.
     *
     * @param nights 날짜를 정하지 않았을 때의 여행 길이(박). null이면 1박부터 찾는다
     * @param memberId 이 회원이 올린 매물은 추천하지 않는다
     */
    public RecommendResponse recommend(CourseConditions conditions, Integer nights, Long memberId) {
        return recommend(conditions, nights, memberId, null);
    }

    /**
     * @param anchorProductId 코스에 꼭 넣을 중심 매물. 그 매물의 지역과 날짜로 여행을 정한다 ({@link AnchorTrip})
     */
    public RecommendResponse recommend(CourseConditions conditions, Integer nights, Long memberId, Long anchorProductId) {
        long started = System.nanoTime();
        LocalDate today = LocalDate.now(clock);
        if (anchorProductId != null) {
            conditions = AnchorTrip.conditions(conditions, nights, anchorProduct(anchorProductId, memberId));
            nights = null;
        }
        validate(conditions, today);
        boolean random = conditions.nothingChosen() && nights == null;
        String requestId = "rec-" + today.format(REQUEST_DATE) + "-" + UUID.randomUUID().toString().substring(0, 8);

        Long excludedSellerId = excludedSellerId(memberId);
        SearchSpec spec = SearchSpec.from(conditions, nights, today, excludedSellerId).withKeptProductIds(idsOf(anchorProductId));
        if (spec.endDate().isBefore(spec.startDate())) {
            throw new InvalidRequestException("endDate가 기준일(" + today + ")보다 과거");
        }
        String cacheKey = conditionKey(today, conditions) + "|" + nights + (excludedSellerId == null ? "" : "|-" + excludedSellerId)
                + (anchorProductId == null ? "" : "|@" + anchorProductId);
        // 그사이 팔리거나 수정된 매물이 있으면 캐시를 쓰지 않고 다시 탐색한다
        Optional<CachedRecommendation> cached = random ? Optional.empty() : store.findByConditions(cacheKey)
                .filter(hit -> candidateFilter.isCurrent(hit.productVersions()));
        if (cached.isPresent()) {
            CachedRecommendation hit = cached.get();
            RecommendResponse response = new RecommendResponse(requestId, hit.courses(), false, hit.relaxed(), hit.nextAction());
            store.saveSession(new RecommendSession(requestId, conditions, response, anchorProductId));
            reports.save(new SearchReport(requestId, LocalDateTime.now(clock), true, false, candidateFilter.countOnSale(),
                    List.of(), 0, 0, hit.courses().size(), 0, elapsedMs(started)));
            log.info("recommend requestId={} cacheHit=true courses={} totalMs={}", requestId, hit.courses().size(), elapsedMs(started));
            return response;
        }

        SearchOutcome outcome = search(spec, today, random);
        List<SearchReport.Step> steps = new ArrayList<>(List.of(outcome.step(null)));
        List<String> relaxed = new ArrayList<>();
        for (Relaxation relaxation : Relaxation.values()) {
            if (!outcome.ranked().isEmpty()) {
                break;
            }
            if (!relaxation.applicable(spec)) {
                continue;
            }
            spec = relaxation.apply(spec);
            relaxed.add(relaxation.name());
            outcome = search(spec, today, random);
            steps.add(outcome.step(relaxation.name()));
        }

        long verifyStarted = System.nanoTime();
        // 코스마다 목적(가성비, 이동 최소 등)을 하나씩 붙여 고른다. 무작위 추천은 목적 없이
        List<CoursePurpose> purposes = random ? List.of()
                : CoursePurpose.forRequest(spec.travelStyle(), !spec.preferences().isEmpty());
        TravelTimeVerifier.Verification verification = verifier.select(
                random ? sample(outcome.ranked()) : outcome.ranked(), props.courseCount(), purposes);
        long verifyMs = elapsedMs(verifyStarted);
        List<CourseCandidate> selectedCourses = verification.selected().stream().map(CourseSelector.Selected::course).toList();

        ScheduleFiller.Result fill = filler.fillAll(selectedCourses, conditions.preferences(), conditions.travelStyle());

        // 검증에서 경로 API가 실패했으면 화면용 이동시간을 구하려고 다시 부르지 않는다
        boolean routeApiOk = verification.stats().failures() == 0;
        List<CourseDto> courses = new ArrayList<>();
        boolean fallback = false;
        for (int i = 0; i < verification.selected().size(); i++) {
            CourseSelector.Selected selected = verification.selected().get(i);
            TravelTimeVerifier.CourseTravel travel = verification.travelOf(selected.course());
            ScheduleFiller.CourseFill courseFill = fill.fillOf(selected.course());
            fallback |= travel.failed() || courseFill.failed();
            courses.add(toDto(i + 1, selected, travel, courseFill, routeApiOk));
        }
        List<String> relaxedOrNull = relaxed.isEmpty() ? null : List.copyOf(relaxed);
        String nextAction = courses.isEmpty() ? NEXT_ACTION_WANTED_POST : null;

        // 대체 동작을 쓴 결과와 빈 결과는 캐시하지 않는다 (외부 API가 회복되거나 새 상품이 올라오면 바로 반영되게)
        boolean cachedNow = !random && !fallback && !courses.isEmpty();
        if (cachedNow) {
            store.putByConditions(cacheKey, new CachedRecommendation(courses, relaxedOrNull, nextAction));
        }
        RecommendResponse response = new RecommendResponse(requestId, courses, fallback, relaxedOrNull, nextAction);
        store.saveSession(new RecommendSession(requestId, conditions, response, anchorProductId));
        reports.save(new SearchReport(requestId, LocalDateTime.now(clock), false, random, candidateFilter.countOnSale(),
                steps, outcome.ranked().size(), verification.rejectedCount(), courses.size(), verifyMs, elapsedMs(started)));

        log.info("recommend requestId={} cacheHit=false random={} courses={} relaxed={} regions={} candidates={} runs={} nodes={} truncated={} "
                        + "filterMs={} engineMs={} verifyMs={} verifyRejected={} routeCalls={} routeCacheHits={} routeFailures={} "
                        + "fillMs={} placeCalls={} placeCacheHits={} placeFailures={} fallback={} cached={} totalMs={}",
                requestId, random, courses.size(), relaxed, outcome.regions(), outcome.candidateCount(), outcome.runs(),
                outcome.nodes(), outcome.truncated(), outcome.filterMs(), outcome.engineMs(), verifyMs,
                verification.rejectedCount(), verification.stats().apiCalls(), verification.stats().cacheHits(),
                verification.stats().failures(), fill.stats().elapsedMs(), fill.stats().apiCalls(),
                fill.stats().cacheHits(), fill.stats().failures(), fallback, cachedNow, elapsedMs(started));
        return response;
    }

    /**
     * 조건 하나를 바꿔 보는 탐색 (대안 제안용). 조건 완화, 이동시간 검증, 주변 장소 채우기 없이 엔진이 고른 순서만 돌려준다.
     * LLM과 외부 API를 부르지 않는다.
     */
    public List<CourseCandidate> probe(CourseConditions conditions, Integer nights, Long memberId) {
        LocalDate today = LocalDate.now(clock);
        if (!conditionValidator.validate(conditions, today).isEmpty()) {
            return List.of();
        }
        SearchSpec spec = SearchSpec.from(conditions, nights, today, excludedSellerId(memberId));
        if (spec.endDate().isBefore(spec.startDate())) {
            return List.of();
        }
        return search(spec, today, false).ranked();
    }

    /**
     * 추천한 코스에서 매물 하나만 다른 것으로 바꾼다. 바꾼 결과를 보관하므로 이어서 저장하거나 또 바꿀 수 있다.
     *
     * @param excludedIds 이미 보여줘서 다시 나오면 안 되는 매물
     */
    public CourseDto replaceItem(String requestId, int rank, long productId, Set<Long> excludedIds, Long memberId) {
        return replaceItem(requestId, rank, productId, excludedIds, memberId, p -> true);
    }

    /**
     * @param allowed 바꿀 매물의 조건 ("더 싼 것", "실내"). 코스에 이미 있는 매물에는 적용하지 않는다
     */
    public CourseDto replaceItem(String requestId, int rank, long productId, Set<Long> excludedIds, Long memberId,
                                 Predicate<Product> allowed) {
        EditContext ctx = editContext(requestId, rank, memberId);
        RecommendSession session = ctx.session();
        RecommendResponse response = session.response();
        CourseDto course = ctx.course();
        Set<Long> courseIds = ctx.courseIds();
        SearchSpec spec = ctx.spec();
        if (!courseIds.contains(productId)) {
            throw new InvalidRequestException("코스에 없는 매물입니다.");
        }
        if (Long.valueOf(productId).equals(session.anchorProductId())) {
            throw new InvalidRequestException("코스의 중심 매물은 바꿀 수 없어요.");
        }
        List<Product> candidates = candidates(spec, course.region()).stream()
                .filter(p -> courseIds.contains(p.getId()) || allowed.test(p))
                .toList();
        EngineInput input = new EngineInput(course.startDate(), course.endDate(), spec.budget(), candidates,
                !spec.preferences().isEmpty(), preferenceMatches(candidates, spec.preferences()), props.maxNodes(),
                LocalDate.now(clock), mustGroups(spec, candidates), spec.allNights(),
                tagGroups(candidates, spec.preferences()));
        List<CourseCandidate> replaced = engineFor(spec.pace(), spec.travelStyle()).replace(input, courseIds, productId, excludedIds);
        if (replaced == null) {
            throw new NotFoundException("COURSE_CHANGED", "코스의 매물이 바뀌었습니다. 다시 추천받아 주세요.");
        }
        TravelTimeVerifier.Verification verification = verifier.select(replaced, 1);
        if (verification.selected().isEmpty()) {
            throw new NotFoundException("REPLACEMENT_NOT_FOUND", "바꿀 수 있는 다른 매물이 없습니다.");
        }
        CourseSelector.Selected selected = verification.selected().get(0);
        TravelTimeVerifier.CourseTravel travel = verification.travelOf(selected.course());
        ScheduleFiller.CourseFill fill = filler.fillAll(List.of(selected.course()), spec.preferences(), spec.travelStyle())
                .fillOf(selected.course());
        CourseDto changed = toDto(rank, selected, travel, fill, verification.stats().failures() == 0).withPurposeOf(course);
        saveEdited(session, changed, travel.failed() || fill.failed());
        return changed;
    }

    /** 추천 결과 하나를 고칠 때 쓰는 것: 세션, 그 코스, 추천할 때와 같은 탐색 조건(넓힌 조건 포함, 코스 날짜로 좁힘) */
    private record EditContext(RecommendSession session, CourseDto course, Set<Long> courseIds, SearchSpec spec) {
    }

    private EditContext editContext(String requestId, int rank, Long memberId) {
        RecommendSession session = store.findSession(requestId).orElseThrow(CourseRecommendService::resultNotFound);
        RecommendResponse response = session.response();
        CourseDto course = response.courses().stream().filter(c -> c.rank() == rank).findFirst()
                .orElseThrow(CourseRecommendService::resultNotFound);
        Set<Long> courseIds = course.items().stream().map(CourseItemDto::productId).collect(Collectors.toSet());
        // 추천할 때 넓힌 조건까지 그대로 적용해야 지금 코스의 매물이 후보에 들어온다
        SearchSpec spec = SearchSpec.from(session.conditions(), null, LocalDate.now(clock), excludedSellerId(memberId))
                .withKeptProductIds(idsOf(session.anchorProductId()));
        for (String relaxed : response.relaxed() == null ? List.<String>of() : response.relaxed()) {
            spec = Relaxation.valueOf(relaxed).apply(spec);
        }
        return new EditContext(session, course, courseIds, spec.withTrip(course.startDate(), course.endDate()));
    }

    private void saveEdited(RecommendSession session, CourseDto changed, boolean fallback) {
        RecommendResponse response = session.response();
        List<CourseDto> courses = response.courses().stream().map(c -> c.rank() == changed.rank() ? changed : c).toList();
        store.saveSession(new RecommendSession(session.requestId(), session.conditions(), new RecommendResponse(
                session.requestId(), courses, response.fallback() || fallback, response.relaxed(), response.nextAction()),
                session.anchorProductId()));
    }

    /**
     * 추천 코스에서 매물을 빼거나 하나 더한다. 남길 매물은 모두 그대로 담는다.
     * 더할 때는 allowedNew를 만족하는 매물을 하나씩 넣어 보고(예산·시간·이동 제약은 엔진이 확인) 점수가 가장 높은 코스를 고른다.
     *
     * @param keep 그대로 둘 매물. 빼기면 뺄 매물을 뺀 나머지
     * @param add true면 매물 하나를 더한다
     * @return 고친 코스. 조건에 맞게 만들 수 없으면 REPLACEMENT_NOT_FOUND
     */
    public CourseDto recompose(String requestId, int rank, Set<Long> keep, boolean add, Predicate<Product> allowedNew,
                               Long memberId) {
        EditContext ctx = editContext(requestId, rank, memberId);
        if (!ctx.courseIds().containsAll(keep) || keep.isEmpty()) {
            throw new InvalidRequestException("코스에 남길 매물이 없어요.");
        }
        Long anchor = ctx.session().anchorProductId();
        if (anchor != null && ctx.courseIds().contains(anchor) && !keep.contains(anchor)) {
            throw new InvalidRequestException("코스의 중심 매물은 뺄 수 없어요.");
        }
        SearchSpec spec = ctx.spec();
        CourseDto course = ctx.course();
        List<Product> all = candidates(spec, course.region());
        List<Product> kept = all.stream().filter(p -> keep.contains(p.getId())).toList();
        if (kept.size() != keep.size()) {
            throw new NotFoundException("COURSE_CHANGED", "코스의 매물이 바뀌었습니다. 다시 추천받아 주세요.");
        }
        List<List<Product>> tries = new ArrayList<>();
        if (add) {
            all.stream().filter(p -> !ctx.courseIds().contains(p.getId()) && allowedNew.test(p)).forEach(p -> {
                List<Product> next = new ArrayList<>(kept);
                next.add(p);
                tries.add(next);
            });
        } else {
            tries.add(kept);
        }
        CombinationEngine engine = engineFor(spec.pace(), spec.travelStyle());
        List<CourseCandidate> found = new ArrayList<>();
        for (List<Product> products : tries) {
            List<Set<Long>> groups = new ArrayList<>(tagGroups(products, spec.requiredActivities()));
            products.forEach(p -> groups.add(Set.of(p.getId())));
            engine.search(new EngineInput(course.startDate(), course.endDate(), spec.budget(), products,
                    !spec.preferences().isEmpty(), preferenceMatches(products, spec.preferences()), 10_000, LocalDate.now(clock),
                    groups, spec.allNights(), tagGroups(products, spec.preferences()))).courses().stream()
                    .filter(c -> c.products().size() == products.size())
                    .findFirst().ifPresent(found::add);
        }
        found.sort(Comparator.comparingDouble(CourseCandidate::score).reversed());
        TravelTimeVerifier.Verification verification = verifier.select(found, 1);
        if (verification.selected().isEmpty()) {
            throw new NotFoundException("REPLACEMENT_NOT_FOUND", "조건에 맞게 코스를 고칠 수 없어요.");
        }
        CourseSelector.Selected selected = verification.selected().get(0);
        TravelTimeVerifier.CourseTravel travel = verification.travelOf(selected.course());
        ScheduleFiller.CourseFill fill = filler.fillAll(List.of(selected.course()), spec.preferences(), spec.travelStyle())
                .fillOf(selected.course());
        CourseDto changed = toDto(rank, selected, travel, fill, verification.stats().failures() == 0).withPurposeOf(course);
        saveEdited(ctx.session(), changed, travel.failed() || fill.failed());
        return changed;
    }

    /** 코스의 예산. 정하지 않았으면 null */
    public Integer budgetOf(String requestId) {
        return store.findSession(requestId).map(s -> s.conditions().budget()).orElse(null);
    }

    /**
     * 저장한 코스에서 판매가 끝난 매물만 다른 매물로 채운 코스. 남은 매물은 모두 그대로 담고, 같은 날짜·지역에서 다시 찾는다.
     * 판 매물과 같은 유형을 새로 넣은 코스를 먼저, 최대 3개를 돌려준다. 결과는 requestId로 보관해 저장 코스에 적용할 수 있다.
     * LLM은 부르지 않는다.
     *
     * @param conditions 저장 코스의 날짜·지역·인원·예산
     * @param keptIds 그대로 둘 매물 (아직 판매 중)
     * @param soldTypes 판매가 끝난 매물의 유형
     */
    public RecommendResponse repair(CourseConditions conditions, List<Long> keptIds, Set<ProductType> soldTypes, Long memberId) {
        LocalDate today = LocalDate.now(clock);
        validate(conditions, today);
        String requestId = "fix-" + today.format(REQUEST_DATE) + "-" + UUID.randomUUID().toString().substring(0, 8);
        SearchSpec spec = SearchSpec.from(conditions, null, today, excludedSellerId(memberId)).withKeptProductIds(keptIds);
        Set<Long> kept = Set.copyOf(keptIds);
        List<CourseCandidate> sameType = new ArrayList<>();
        List<CourseCandidate> other = new ArrayList<>();
        for (CourseCandidate course : search(spec, today, false).ranked()) {
            List<Product> added = course.products().stream().filter(p -> !kept.contains(p.getId())).toList();
            if (added.stream().anyMatch(p -> soldTypes.contains(p.getType()))) {
                sameType.add(course);
            } else if (!added.isEmpty()) {
                other.add(course);
            }
        }
        // 같은 유형으로 채운 코스를 먼저 고르고, 모자라면 다른 유형으로 채운 코스를 더한다
        TravelTimeVerifier.Verification first = verifier.select(sameType, props.courseCount());
        List<TravelTimeVerifier.Verification> verifications = new ArrayList<>(List.of(first));
        if (first.selected().size() < props.courseCount()) {
            verifications.add(verifier.select(other, props.courseCount() - first.selected().size()));
        }
        List<CourseSelector.Selected> picked = new ArrayList<>();
        verifications.forEach(v -> picked.addAll(v.selected()));
        ScheduleFiller.Result fill = filler.fillAll(picked.stream().map(CourseSelector.Selected::course).toList(),
                conditions.preferences(), conditions.travelStyle());
        List<CourseDto> courses = new ArrayList<>();
        boolean fallback = false;
        for (TravelTimeVerifier.Verification verification : verifications) {
            boolean routeApiOk = verification.stats().failures() == 0;
            for (CourseSelector.Selected selected : verification.selected()) {
                TravelTimeVerifier.CourseTravel travel = verification.travelOf(selected.course());
                ScheduleFiller.CourseFill courseFill = fill.fillOf(selected.course());
                fallback |= travel.failed() || courseFill.failed();
                courses.add(toDto(courses.size() + 1, selected, travel, courseFill, routeApiOk));
            }
        }
        RecommendResponse response = new RecommendResponse(requestId, courses, fallback, null, null);
        store.saveSession(new RecommendSession(requestId, conditions, response));
        log.info("repair requestId={} kept={} soldTypes={} courses={}", requestId, keptIds.size(), soldTypes, courses.size());
        return response;
    }

    /**
     * 코스 알림용: 저장한 조건 그대로(넓히지 않고) 찾았을 때 이 매물이 들어간 코스가 나오고, 그 코스가 지금 추천하면 3개 안에 드는지.
     * 이미 코스가 나오는 조건으로 만든 알림이 그 지역에 매물이 올라올 때마다 울리지 않게, 추천 3개에 들어야 알린다.
     * 코스가 없던 조건이면 새 매물로 생긴 코스는 대개 3개 안에 든다. 이동시간 검증까지 통과해야 true다. LLM은 부르지 않는다.
     *
     * @param memberId 조건을 저장한 회원. 이 회원이 올린 매물은 빼고 찾는다
     */
    public boolean completesCourse(CourseConditions conditions, Integer nights, long productId, String productRegion,
                                   Long memberId) {
        LocalDate today = LocalDate.now(clock);
        if (!conditionValidator.validate(conditions, today).isEmpty()) {
            return false;
        }
        SearchSpec spec = SearchSpec.from(conditions, nights, today, excludedSellerId(memberId));
        if (spec.endDate().isBefore(spec.startDate())
                || (spec.region() != null && !spec.region().equals(productRegion))) {
            return false;
        }
        spec = spec.withRegion(productRegion).withIncludeNeighbors(false);
        List<Product> candidates = candidates(spec, productRegion);
        if (candidates.stream().noneMatch(p -> p.getId() == productId)) {
            return false;
        }
        Map<String, List<Product>> byRegion = Map.of(productRegion, candidates);
        List<Trip> trips = new ArrayList<>();
        if (spec.hasOpenDates()) {
            spec.openNights().forEach(n -> trips.addAll(openTrips(byRegion, n)));
        } else {
            trips.addAll(fixedTrips(spec, byRegion, today));
        }
        List<Trip> withProduct = trips.stream()
                .filter(trip -> trip.candidates().stream().anyMatch(p -> p.getId() == productId)).toList();
        List<CourseCandidate> courses = explore(spec, List.of(productRegion), byRegion, withProduct, 0, today).ranked().stream()
                .filter(course -> course.productIds().contains(productId)).toList();
        if (courses.isEmpty() || verifier.select(courses, 1).selected().isEmpty()) {
            return false;
        }
        // 지금 추천하면 나오는 3개(목적별 선택 포함)에 이 매물이 든 코스가 있는지
        SearchSpec full = SearchSpec.from(conditions, nights, today, excludedSellerId(memberId));
        List<CourseCandidate> ranked = new ArrayList<>(search(full, today, false).ranked());
        ranked.addAll(courses);
        ranked.sort(Comparator.comparingDouble(CourseCandidate::score).reversed());
        return verifier.select(ranked, props.courseCount(),
                        CoursePurpose.forRequest(full.travelStyle(), !full.preferences().isEmpty()))
                .selected().stream().anyMatch(s -> s.course().productIds().contains(productId));
    }

    /**
     * 피하고 싶은 취향과 맞는 매물을 뺀 후보. 꼭 할 활동의 매물이 후보 개수 제한에 잘렸으면 몇 개를 더 읽어 넣는다.
     */
    private List<Product> candidates(SearchSpec spec, String region) {
        List<Product> found = new ArrayList<>(candidateFilter.findCandidates(spec, region));
        List<Long> kept = spec.keptProductIds();
        Set<Long> foundIds = found.stream().map(Product::getId).collect(Collectors.toSet());
        List<Long> missing = kept.stream().filter(id -> !foundIds.contains(id)).toList();
        if (!missing.isEmpty()) {
            candidateFilter.findSellable(missing, spec.excludedSellerId()).stream()
                    .filter(p -> p.getRegionCode().equals(region))
                    .forEach(found::add);
        }
        for (String activity : spec.requiredActivities()) {
            if (found.stream().noneMatch(p -> p.matches(activity, preferenceTags))) {
                Set<Long> ids = found.stream().map(Product::getId).collect(Collectors.toSet());
                found.addAll(candidateFilter.findMatching(spec, region,
                        p -> !ids.contains(p.getId()) && p.matches(activity, preferenceTags), REQUIRED_EXTRA));
            }
        }
        if (spec.avoid().isEmpty()) {
            return found;
        }
        return found.stream()
                .filter(p -> kept.contains(p.getId()) || spec.avoid().stream().noneMatch(tag -> p.matches(tag, preferenceTags)))
                .toList();
    }

    /** 코스가 꼭 담아야 하는 묶음: 꼭 할 활동마다 하나, 중심 매물이 있으면 그 매물. */
    private List<Set<Long>> mustGroups(SearchSpec spec, List<Product> candidates) {
        List<Set<Long>> groups = new ArrayList<>(tagGroups(candidates, spec.requiredActivities()));
        for (Long id : spec.keptProductIds()) {
            groups.add(Set.of(id));
        }
        return groups;
    }

    private static List<Long> idsOf(Long id) {
        return id == null ? List.of() : List.of(id);
    }

    /**
     * 코스의 중심이 될 매물. 판매 중이고 위치가 있어야 하며, 자기가 올린 매물은 쓸 수 없다.
     */
    public Product anchorProduct(long productId, Long memberId) {
        return candidateFilter.findSellable(List.of(productId), memberId).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("ANCHOR_UNAVAILABLE",
                        "이 매물로는 코스를 만들 수 없어요. 판매가 끝났거나 내가 올린 매물이에요."));
    }

    /** 꼭 할 활동(또는 선호 태그)마다 그것과 맞는 후보 id. */
    private List<Set<Long>> tagGroups(List<Product> candidates, List<String> activities) {
        return activities.stream()
                .map(activity -> candidates.stream().filter(p -> p.matches(activity, preferenceTags))
                        .map(Product::getId).collect(Collectors.toSet()))
                .toList();
    }

    /** 여유롭게·알차게와 여행 스타일은 하루 체험 수와 점수 가중치가 달라 엔진을 따로 둔다. */
    private CombinationEngine engineFor(String pace, String style) {
        if (pace == null && style == null) {
            return engine;
        }
        return paceEngines.computeIfAbsent(pace + "|" + style, key -> {
            CourseProperties tuned = props.forStyle(style).forPace(pace);
            return new CombinationEngine(tuned, new CourseScorer(tuned.score()));
        });
    }

    private Long excludedSellerId(Long memberId) {
        return memberId != null && candidateFilter.isSelling(memberId) ? memberId : null;
    }

    private static NotFoundException resultNotFound() {
        return new NotFoundException("RECOMMEND_RESULT_NOT_FOUND", "추천 결과가 없거나 만료되었습니다. 다시 추천받아 주세요.");
    }

    /** requestId로 지난 추천 결과를 다시 꺼낸다 (추천 이유 생성, 코스 저장용). */
    public Optional<RecommendSession> findSession(String requestId) {
        return store.findSession(requestId);
    }

    private void validate(CourseConditions c, LocalDate today) {
        List<String> errors = conditionValidator.validate(c, today);
        if (!errors.isEmpty()) {
            throw new InvalidRequestException(String.join(", ", errors));
        }
    }

    /**
     * 조건 캐시 키. 기준일을 넣어 날짜가 바뀌면(과거 날짜 제외 범위가 달라지므로) 다시 계산한다.
     * 목록 값은 순서만 다른 같은 조건이 같은 키가 되도록 정렬한다.
     */
    static String conditionKey(LocalDate today, CourseConditions c) {
        String types = c.productTypes().stream().map(ProductType::name).sorted().collect(Collectors.joining(","));
        String preferences = c.preferences().stream().sorted().collect(Collectors.joining(","));
        String avoid = c.avoid().stream().sorted().collect(Collectors.joining(","));
        String fixed = c.fixedFields().stream().sorted().collect(Collectors.joining(","));
        String required = c.requiredActivities().stream().sorted().collect(Collectors.joining(","));
        return String.join("|", today.toString(), String.valueOf(c.startDate()), String.valueOf(c.endDate()),
                String.valueOf(c.people()), String.valueOf(c.budget()), String.valueOf(c.region()),
                types, preferences, String.valueOf(c.flexibleDays()), avoid, String.valueOf(c.pace()), fixed,
                required, String.valueOf(c.stayPolicy()), String.valueOf(c.travelStyle()));
    }

    // ------------------------------------------------------------------

    /**
     * @param ranked 모든 지역·날짜 이동에서 나온 코스 후보, 점수 내림차순
     */
    private record SearchOutcome(List<CourseCandidate> ranked, List<String> regions, int candidateCount,
                                 int runs, long nodes, boolean truncated, long filterMs, long engineMs, EngineStats stats) {

        SearchReport.Step step(String relaxation) {
            return new SearchReport.Step(relaxation, regions, candidateCount, runs, stats, ranked.size(), filterMs, engineMs);
        }

        /** 날짜를 정하지 않아 여행 길이를 늘려 가며 다시 찾았을 때 앞의 탐색 숫자를 더한다. */
        SearchOutcome after(SearchOutcome earlier) {
            return new SearchOutcome(ranked, regions, candidateCount, earlier.runs + runs, earlier.nodes + nodes,
                    earlier.truncated || truncated, filterMs, earlier.engineMs + engineMs, earlier.stats.plus(stats));
        }
    }

    /** 여행 하나를 찾을 기간과 그 기간의 후보. */
    private record Trip(LocalDate start, LocalDate end, List<Product> candidates) {
    }

    private SearchOutcome search(SearchSpec spec, LocalDate today, boolean random) {
        long filterStarted = System.nanoTime();
        List<String> regions = random ? candidateFilter.randomRegions(spec) : candidateFilter.searchRegions(spec);
        Map<String, List<Product>> candidatesByRegion = new LinkedHashMap<>();
        for (String region : regions) {
            List<Product> candidates = candidates(spec, region);
            if (!candidates.isEmpty()) {
                candidatesByRegion.put(region, candidates);
            }
        }
        long filterMs = elapsedMs(filterStarted);

        if (!spec.hasOpenDates()) {
            return explore(spec, regions, candidatesByRegion, fixedTrips(spec, candidatesByRegion, today), filterMs, today);
        }
        SearchOutcome outcome = null;
        for (int nights : spec.openNights()) {
            SearchOutcome next = explore(spec, regions, candidatesByRegion, openTrips(candidatesByRegion, nights), filterMs, today);
            outcome = outcome == null ? next : next.after(outcome);
            if (!outcome.ranked().isEmpty()) {
                break;
            }
        }
        return outcome;
    }

    /** 날짜 유연성 ±N일이면 여행 기간을 하루씩 옮겨 가며 각각 탐색한다 (과거 날짜는 제외). */
    private static List<Trip> fixedTrips(SearchSpec spec, Map<String, List<Product>> candidatesByRegion, LocalDate today) {
        List<Trip> trips = new ArrayList<>();
        for (List<Product> candidates : candidatesByRegion.values()) {
            for (int offset = -spec.flexibleDays(); offset <= spec.flexibleDays(); offset++) {
                if (!spec.startDate().plusDays(offset).isBefore(today)) {
                    trips.add(new Trip(spec.startDate().plusDays(offset), spec.endDate().plusDays(offset), candidates));
                }
            }
        }
        return trips;
    }

    /** 날짜를 정하지 않았으면 매물이 시작하는 날마다 출발해 본다. 후보는 할인율 순이라 앞에서부터 자른다. */
    private List<Trip> openTrips(Map<String, List<Product>> candidatesByRegion, int nights) {
        List<Trip> trips = new ArrayList<>();
        for (List<Product> candidates : candidatesByRegion.values()) {
            candidates.stream().map(p -> p.getStartAt().toLocalDate()).distinct().sorted().forEach(start -> {
                LocalDate end = start.plusDays(nights);
                trips.add(new Trip(start, end, candidates.stream()
                        .filter(p -> !p.getStartAt().isBefore(start.atStartOfDay())
                                && !p.getEndAt().isAfter(end.plusDays(1).atStartOfDay()))
                        .limit(props.candidateLimit())
                        .toList()));
            });
        }
        return trips;
    }

    private SearchOutcome explore(SearchSpec spec, List<String> regions, Map<String, List<Product>> candidatesByRegion,
                                  List<Trip> trips, long filterMs, LocalDate today) {
        int runs = trips.size();
        int nodesPerRun = runs == 0 ? 0 : Math.max(1_000, props.maxNodes() / runs);
        long engineStarted = System.nanoTime();
        List<CourseCandidate> all = new ArrayList<>();
        long nodes = 0;
        boolean truncated = false;
        EngineStats stats = EngineStats.EMPTY;
        for (Trip trip : trips) {
            EngineResult result = engineFor(spec.pace(), spec.travelStyle()).search(new EngineInput(trip.start(), trip.end(), spec.budget(), trip.candidates(),
                    !spec.preferences().isEmpty(), preferenceMatches(trip.candidates(), spec.preferences()), nodesPerRun,
                    today, mustGroups(spec, trip.candidates()), spec.allNights(),
                    tagGroups(trip.candidates(), spec.preferences())));
            all.addAll(result.courses());
            nodes += result.exploredNodes();
            truncated |= result.truncated();
            stats = stats.plus(result.stats());
        }
        all.sort(Comparator.comparingDouble(CourseCandidate::score).reversed());
        long engineMs = elapsedMs(engineStarted);

        int candidateCount = candidatesByRegion.values().stream().mapToInt(List::size).sum();
        return new SearchOutcome(all, regions, candidateCount, runs, nodes, truncated, filterMs, engineMs, stats);
    }

    /** 지역과 출발일마다 점수가 높은 코스만 남긴 뒤 무작위로 뽑는다. 점수 내림차순은 유지한다. */
    private static List<CourseCandidate> sample(List<CourseCandidate> ranked) {
        Map<String, Integer> picked = new HashMap<>();
        List<CourseCandidate> pool = new ArrayList<>(ranked.stream()
                .filter(c -> picked.merge(c.products().get(0).getRegionCode() + c.startDate(), 1, Integer::sum) <= RANDOM_PER_TRIP)
                .toList());
        Collections.shuffle(pool);
        return pool.stream().limit(RANDOM_POOL)
                .sorted(Comparator.comparingDouble(CourseCandidate::score).reversed())
                .toList();
    }

    private Set<Long> preferenceMatches(List<Product> candidates, List<String> preferences) {
        if (preferences.isEmpty()) {
            return Set.of();
        }
        return candidates.stream()
                .filter(p -> preferences.stream().anyMatch(pref -> p.matches(pref, preferenceTags)))
                .map(Product::getId)
                .collect(Collectors.toUnmodifiableSet());
    }

    // ------------------------------------------------------------------
    // 응답 조립
    // ------------------------------------------------------------------

    private CourseDto toDto(int rank, CourseSelector.Selected selected, TravelTimeVerifier.CourseTravel travel,
                            ScheduleFiller.CourseFill fill, boolean routeApiOk) {
        CourseCandidate course = selected.course();
        List<Product> ordered = course.products().stream()
                .sorted(Comparator.comparing(engine::effectiveStart))
                .toList();

        // 양도 상품과 채운 장소를 날짜별로 시간순으로 섞어 seq를 매긴다 (시각이 같으면 양도 상품 먼저)
        record Entry(int dayNo, LocalDateTime at, int kind, int index) {
        }
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < ordered.size(); i++) {
            LocalDateTime start = engine.effectiveStart(ordered.get(i));
            entries.add(new Entry(dayNo(course, start), start, 0, i));
        }
        for (int i = 0; i < fill.fills().size(); i++) {
            ScheduleFiller.Fill f = fill.fills().get(i);
            entries.add(new Entry(f.dayIndex() + 1, f.suggestedAt(), 1, i));
        }
        entries.sort(Comparator.comparingInt(Entry::dayNo).thenComparing(Entry::at).thenComparingInt(Entry::kind));
        Map<Integer, Integer> seqByDay = new HashMap<>();
        int[] itemSeq = new int[ordered.size()];
        int[] fillSeq = new int[fill.fills().size()];
        for (Entry e : entries) {
            int seq = seqByDay.merge(e.dayNo(), 1, Integer::sum);
            if (e.kind() == 0) {
                itemSeq[e.index()] = seq;
            } else {
                fillSeq[e.index()] = seq;
            }
        }
        List<ScheduleTravel.Travel> travels = scheduleTravel.fromPrevious(course.startDate(), entries.stream()
                .map(e -> e.kind() == 0 ? stop(e.dayNo(), ordered.get(e.index())) : stop(e.dayNo(), fill.fills().get(e.index())))
                .toList(), routeApiOk);
        ScheduleTravel.Travel[] itemTravel = new ScheduleTravel.Travel[ordered.size()];
        ScheduleTravel.Travel[] fillTravel = new ScheduleTravel.Travel[fill.fills().size()];
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            (e.kind() == 0 ? itemTravel : fillTravel)[e.index()] = travels.get(i);
        }

        List<CourseItemDto> items = new ArrayList<>();
        for (int i = 0; i < ordered.size(); i++) {
            Product p = ordered.get(i);
            LocalDateTime start = engine.effectiveStart(p);
            items.add(new CourseItemDto(p.getId(), p.getVersion(), p.getType(), p.getTitle(),
                    start, engine.effectiveEnd(p), p.getTransferPrice(), p.getOriginPrice(),
                    dayNo(course, start), itemSeq[i],
                    itemTravel[i].minutes(), itemTravel[i].estimated(), p.getPeople(), p.getThumbnailUrl(),
                    p.getLat(), p.getLng(), p.getTags()));
        }
        List<FillerDto> fillers = new ArrayList<>();
        for (int i = 0; i < fill.fills().size(); i++) {
            ScheduleFiller.Fill f = fill.fills().get(i);
            fillers.add(new FillerDto(f.place().contentId(), f.place().type().name(), f.place().title(),
                    f.place().lat(), f.place().lng(), f.place().address(), f.place().imageUrl(),
                    f.suggestedAt(), f.dayIndex() + 1, fillSeq[i],
                    fillTravel[i].minutes(), fillTravel[i].estimated()));
        }
        return new CourseDto(
                rank,
                course.startDate(),
                course.endDate(),
                course.products().get(0).getRegionCode(),
                items,
                fillers,
                course.metrics().totalPrice(),
                course.metrics().totalOriginPrice(),
                Math.round(selected.finalScore() * 1000) / 1000.0,
                travel.estimated(),
                selected.purpose() == null ? null : selected.purpose().name(),
                selected.purpose() == null ? null : selected.purpose().label());
    }

    private ScheduleTravel.Stop stop(int dayNo, Product p) {
        boolean stay = p.getType().isStay();
        return new ScheduleTravel.Stop(dayNo, p.getLat(), p.getLng(), true,
                stay ? engine.effectiveStart(p).toLocalDate() : null, stay ? engine.effectiveEnd(p).toLocalDate() : null);
    }

    private static ScheduleTravel.Stop stop(int dayNo, ScheduleFiller.Fill f) {
        return ScheduleTravel.Stop.place(dayNo, f.place().lat(), f.place().lng());
    }

    private static int dayNo(CourseCandidate course, LocalDateTime at) {
        return (int) ChronoUnit.DAYS.between(course.startDate(), at.toLocalDate()) + 1;
    }

    private static long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
