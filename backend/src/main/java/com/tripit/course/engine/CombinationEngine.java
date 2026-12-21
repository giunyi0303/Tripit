package com.tripit.course.engine;

import com.tripit.course.CourseProperties;
import com.tripit.course.product.Product;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * 상품 조합 엔진 (노션 3장). 백트래킹으로 유효한 조합을 모두 훑으면서 점수 상위 코스를 모은다.
 *
 * <h3>코스 구조</h3>
 * <ul>
 *   <li>숙박은 "밤 단위 슬롯". 여행 기간의 n번째 밤을 하나의 숙박만 차지한다.</li>
 *   <li>체험·입장권은 숙박이 차지한 밤 시간(22시~다음 날 체크아웃)과 겹치면 안 된다. 체크인한 뒤의 저녁 일정은
 *       넣을 수 있지만, 체크인 시각에 다른 일정 중이면 안 되므로 체크인 30분은 비워 둔다.
 *       끝나는 시각과 시작 시각이 같으면 허용한다.</li>
 * </ul>
 *
 * <h3>점수</h3>
 * 숙소만 있는 코스가 1등이 되지 않도록 낮 일정 커버율과 구성 적정도(상품 3개 근처 우대)를 반영한다 (CourseScorer).
 *
 * <h3>가지치기</h3>
 * 예산 초과, 같은 밤 숙박 2개, 체험 시간 충돌, 하루 체험 수 초과, 같은 날 직선거리 이동 과도,
 * 같은 날 체험 사이 간격이 추정 이동시간보다 짧은 경우.
 *
 * <p>DB·스프링에 의존하지 않는 순수 클래스라서 단위 테스트와 성능 측정을 따로 할 수 있다.
 */
public class CombinationEngine {

    private static final int CHECK_IN_MINUTES = 30;

    private final CourseProperties props;
    private final CourseScorer scorer;

    public CombinationEngine(CourseProperties props, CourseScorer scorer) {
        this.props = props;
        this.scorer = scorer;
    }

    public EngineResult search(EngineInput input) {
        int nights = (int) ChronoUnit.DAYS.between(input.tripStart(), input.tripEnd());
        if (nights < 0 || nights > 62) {
            return new EngineResult(List.of(), 0, false, EngineStats.EMPTY);
        }
        List<Slot> slots = new ArrayList<>();
        for (Product product : input.candidates()) {
            Slot slot = toSlot(product, input, nights);
            if (slot != null) {
                slots.add(slot);
            }
        }
        // 할인율이 큰 상품부터 탐색해야 노드 상한에 걸려도 좋은 조합이 먼저 나온다.
        // 꼭 할 활동이 있으면 그 상품을 먼저 넣어 본다. 뒤에 두면 노드 상한에 걸려 한 번도 넣어 보지 못할 수 있다
        slots.sort(Comparator.comparing((Slot s) -> s.requiredMask() == 0)
                .thenComparing(Comparator.comparingDouble((Slot s) -> s.product().discountRate()).reversed())
                .thenComparing(s -> s.product().getId()));

        Search search = new Search(input, slots, nights);
        search.dfs(0);
        Map<PruneReason, Long> rejected = new EnumMap<>(PruneReason.class);
        for (PruneReason reason : PruneReason.values()) {
            rejected.put(reason, search.rejected[reason.ordinal()]);
        }
        EngineStats stats = new EngineStats(input.candidates().size(), slots.size(), Math.pow(2, slots.size()) - 1,
                search.nodes, rejected, search.truncated);
        return new EngineResult(search.sortedResults(), search.nodes, search.truncated, stats);
    }

    /**
     * 품질 평가용 기준선: "단순 최저가 조합". 양도가가 싼 상품부터 제약(예산, 시간, 거리)에 걸리지 않으면 담는다.
     * 엔진과 같은 제약과 같은 점수 함수를 써서, 탐색·점수의 효과만 비교되게 한다.
     *
     * @return 담을 수 있는 상품이 하나도 없으면 null
     */
    public CourseCandidate greedyCheapest(EngineInput input) {
        int nights = (int) ChronoUnit.DAYS.between(input.tripStart(), input.tripEnd());
        if (nights < 0 || nights > 62) {
            return null;
        }
        List<Slot> slots = new ArrayList<>();
        for (Product product : input.candidates()) {
            Slot slot = toSlot(product, input, nights);
            if (slot != null) {
                slots.add(slot);
            }
        }
        slots.sort(Comparator.comparingInt((Slot s) -> s.product().getTransferPrice())
                .thenComparing(s -> s.product().getId()));
        Search search = new Search(input, slots, nights);
        for (Slot slot : slots) {
            search.tryAdd(slot);
        }
        if (search.chosen.isEmpty()) {
            return null;
        }
        search.evaluate();
        List<CourseCandidate> results = search.sortedResults();
        return results.isEmpty() ? null : results.get(0);
    }

    /**
     * 코스에서 매물 하나만 바꾼 조합. 나머지 매물은 그대로 두고, 숙박은 같은 밤을, 체험·입장권은 같은 날을 채우는 것만 찾는다.
     *
     * @param courseIds 지금 코스의 매물
     * @param replacedId 그중 바꿀 매물
     * @param excludedIds 다시 나오면 안 되는 매물
     * @return 점수 내림차순. 지금 코스의 매물이 후보에 없으면(팔렸거나 수정됨) null
     */
    public List<CourseCandidate> replace(EngineInput input, Set<Long> courseIds, long replacedId, Set<Long> excludedIds) {
        int nights = (int) ChronoUnit.DAYS.between(input.tripStart(), input.tripEnd());
        List<Slot> slots = input.candidates().stream()
                .map(p -> toSlot(p, input, nights)).filter(Objects::nonNull).toList();
        Search search = new Search(input, slots, nights);
        Slot replaced = null;
        int found = 0;
        for (Slot slot : slots) {
            if (!courseIds.contains(slot.product().getId())) {
                continue;
            }
            found++;
            if (slot.product().getId() == replacedId) {
                replaced = slot;
            } else if (!search.tryAdd(slot)) {
                return null;
            }
        }
        if (replaced == null || found != courseIds.size()) {
            return null;
        }
        for (Slot slot : slots) {
            long id = slot.product().getId();
            boolean samePlace = slot.stay() == replaced.stay() && slot.day() == replaced.day()
                    && slot.nightMask() == replaced.nightMask();
            if (samePlace && !courseIds.contains(id) && !excludedIds.contains(id) && search.tryAdd(slot)) {
                search.evaluate();
                search.remove(slot);
            }
        }
        return search.sortedResults();
    }

    /** STAY의 체크인 시각. 값이 00:00이면 기본 체크인(15시)으로 가정 (노션 10장). */
    public LocalDateTime effectiveStart(Product p) {
        if (p.getType().isStay() && p.getStartAt().toLocalTime().equals(LocalTime.MIDNIGHT)) {
            return p.getStartAt().toLocalDate().atTime(props.checkInTime());
        }
        return p.getStartAt();
    }

    /** STAY의 체크아웃 시각. 값이 00:00이면 기본 체크아웃(11시)으로 가정. */
    public LocalDateTime effectiveEnd(Product p) {
        if (p.getType().isStay() && p.getEndAt().toLocalTime().equals(LocalTime.MIDNIGHT)) {
            return p.getEndAt().toLocalDate().atTime(props.checkOutTime());
        }
        return p.getEndAt();
    }

    // ------------------------------------------------------------------

    private record Interval(LocalDateTime start, LocalDateTime end) {

        /** 끝과 시작이 같은 시각은 겹침이 아니다. */
        boolean overlaps(Interval o) {
            return start.isBefore(o.end) && o.start.isBefore(end);
        }
    }

    /**
     * 여행 기간 기준으로 위치를 계산해 둔 상품.
     *
     * @param day 체험이면 여행 n일차(0부터), 숙박이면 체크인한 날
     * @param nightCount 숙박한 밤 수 (체험은 0)
     * @param requiredMask 이 상품이 채우는 꼭 할 활동 (EngineInput.requiredGroups의 순서대로 비트)
     */
    private record Slot(Product product, boolean stay, int day, int nightCount, long nightMask,
                        List<Interval> busy, boolean preferred, double urgency, int requiredMask, int preferenceMask) {
    }

    private Slot toSlot(Product p, EngineInput input, int nights) {
        boolean preferred = input.preferenceMatchedIds().contains(p.getId());
        int requiredMask = 0;
        for (int g = 0; g < input.requiredGroups().size() && g < 31; g++) {
            if (input.requiredGroups().get(g).contains(p.getId())) {
                requiredMask |= 1 << g;
            }
        }
        int preferenceMask = 0;
        for (int g = 0; g < input.preferenceGroups().size() && g < 31; g++) {
            if (input.preferenceGroups().get(g).contains(p.getId())) {
                preferenceMask |= 1 << g;
            }
        }
        LocalDateTime start = effectiveStart(p);
        double urgency = input.today() == null ? 0
                : scorer.urgencyOf(ChronoUnit.DAYS.between(input.today(), start.toLocalDate()));
        LocalDateTime end = effectiveEnd(p);
        if (!end.isAfter(start) && !p.getType().isStay()) {
            return null;
        }
        if (p.getType().isStay()) {
            LocalDate in = start.toLocalDate();
            LocalDate out = end.toLocalDate();
            int first = (int) ChronoUnit.DAYS.between(input.tripStart(), in);
            int count = (int) ChronoUnit.DAYS.between(in, out);
            if (first < 0 || count <= 0 || first + count > nights) {
                return null; // 여행 기간 밖의 밤이 포함되거나 당일 여행
            }
            long mask = 0;
            List<Interval> busy = new ArrayList<>();
            busy.add(new Interval(start, start.plusMinutes(CHECK_IN_MINUTES)));
            for (int k = 0; k < count; k++) {
                mask |= 1L << (first + k);
                LocalDate night = in.plusDays(k);
                // 숙박이 차지하는 시간: 그날 밤 22시(늦게 체크인하면 그 시각) ~ 다음 날 체크아웃 시각
                LocalTime from = k == 0 && start.toLocalTime().isAfter(props.eveningEnd()) ? start.toLocalTime() : props.eveningEnd();
                busy.add(new Interval(night.atTime(from), night.plusDays(1).atTime(end.toLocalTime())));
            }
            return new Slot(p, true, first, count, mask, busy, preferred, urgency, requiredMask, preferenceMask);
        }
        int day = (int) ChronoUnit.DAYS.between(input.tripStart(), start.toLocalDate());
        LocalDateTime tripEndExclusive = input.tripEnd().plusDays(1).atStartOfDay();
        if (day < 0 || day > nights || end.isAfter(tripEndExclusive)) {
            return null;
        }
        return new Slot(p, false, day, 0, 0, List.of(new Interval(start, end)), preferred, urgency, requiredMask, preferenceMask);
    }

    /**
     * 백트래킹 상태. 상품을 하나 넣을 때마다(노드) 그 상태를 코스 후보로 평가한다.
     */
    private final class Search {

        private final EngineInput input;
        private final List<Slot> slots;
        private final int nights;
        private final int days;

        private final List<Slot> chosen = new ArrayList<>();
        private final Slot[] stayByNight;
        private final List<List<Slot>> activitiesByDay;
        private final double[] dayKm;
        private long nightMask;
        private int totalPrice;
        private int totalOrigin;
        private int preferredCount;

        private final PriorityQueue<CourseCandidate> top =
                new PriorityQueue<>(Comparator.comparingDouble(CourseCandidate::score));
        private long nodes;
        private boolean truncated;
        private final long[] rejected = new long[PruneReason.values().length];
        private double urgencySum;
        /** 꼭 할 활동마다 지금 코스에 담긴 상품 수 */
        private final int[] requiredHits;
        /** 요청한 선호 태그마다 지금 코스에 담긴 맞는 상품 수 */
        private final int[] preferenceHits;

        Search(EngineInput input, List<Slot> slots, int nights) {
            this.requiredHits = new int[Math.min(input.requiredGroups().size(), 31)];
            this.preferenceHits = new int[Math.min(input.preferenceGroups().size(), 31)];
            this.input = input;
            this.slots = slots;
            this.nights = nights;
            this.days = nights + 1;
            this.stayByNight = new Slot[Math.max(nights, 1)];
            this.activitiesByDay = new ArrayList<>();
            for (int d = 0; d < days; d++) {
                activitiesByDay.add(new ArrayList<>());
            }
            this.dayKm = new double[days];
        }

        void dfs(int from) {
            for (int i = from; i < slots.size(); i++) {
                if (nodes >= input.maxNodes()) {
                    truncated = true;
                    return;
                }
                Slot slot = slots.get(i);
                if (!tryAdd(slot)) {
                    continue;
                }
                nodes++;
                evaluate();
                dfs(i + 1);
                remove(slot);
                if (truncated) {
                    return;
                }
            }
        }

        private boolean tryAdd(Slot slot) {
            Product p = slot.product();
            if ((long) totalPrice + p.getTransferPrice() > input.budget()) {
                return reject(PruneReason.BUDGET);
            }
            if (slot.stay()) {
                if ((nightMask & slot.nightMask()) != 0) {
                    return reject(PruneReason.SAME_NIGHT);
                }
            } else if (activitiesByDay.get(slot.day()).size() >= props.maxActivitiesPerDay()) {
                return reject(PruneReason.DAILY_LIMIT);
            }
            for (Slot other : chosen) {
                for (Interval a : slot.busy()) {
                    for (Interval b : other.busy()) {
                        if (a.overlaps(b)) {
                            return reject(PruneReason.TIME_OVERLAP);
                        }
                    }
                }
            }
            if (!slot.stay() && !enoughGapToMove(slot)) {
                return reject(PruneReason.TRAVEL_GAP); // 앞뒤 체험 사이 간격이 이동시간보다 짧음
            }

            apply(slot);
            int[] affected = affectedDays(slot);
            double[] previousKm = new double[affected.length];
            boolean tooFar = false;
            for (int i = 0; i < affected.length; i++) {
                int d = affected[i];
                previousKm[i] = dayKm[d];
                dayKm[d] = computeDayKm(d);
                if (dayKm[d] > props.maxDailyDistanceKm()) {
                    tooFar = true;
                }
            }
            if (tooFar) {
                for (int i = 0; i < affected.length; i++) {
                    dayKm[affected[i]] = previousKm[i];
                }
                unapply(slot);
                return reject(PruneReason.TOO_FAR); // 같은 날 이동 과도
            }
            return true;
        }

        private boolean reject(PruneReason reason) {
            rejected[reason.ordinal()]++;
            return false;
        }

        /**
         * 같은 날 체험끼리 앞 체험이 끝나고 뒤 체험이 시작하기까지의 간격이 추정 이동시간 이상인지.
         * 숙소는 체크인·체크아웃 시각 안에서 드나드는 시간을 조절할 수 있어 검사하지 않는다.
         */
        private boolean enoughGapToMove(Slot slot) {
            Interval mine = slot.busy().get(0);
            for (Slot other : activitiesByDay.get(slot.day())) {
                Interval theirs = other.busy().get(0);
                boolean otherFirst = !theirs.end().isAfter(mine.start());
                Interval earlier = otherFirst ? theirs : mine;
                Interval later = otherFirst ? mine : theirs;
                Product from = otherFirst ? other.product() : slot.product();
                Product to = otherFirst ? slot.product() : other.product();
                double km = Geo.haversineKm(from.getLat(), from.getLng(), to.getLat(), to.getLng());
                double needed = Geo.estimateMinutes(km, props.detourFactor(), props.travelSpeedKmh());
                if (ChronoUnit.MINUTES.between(earlier.end(), later.start()) < needed) {
                    return false;
                }
            }
            return true;
        }

        private void remove(Slot slot) {
            unapply(slot);
            for (int d : affectedDays(slot)) {
                dayKm[d] = computeDayKm(d);
            }
        }

        private void apply(Slot slot) {
            chosen.add(slot);
            countRequired(slot, 1);
            countPreferences(slot, 1);
            urgencySum += slot.urgency();
            totalPrice += slot.product().getTransferPrice();
            totalOrigin += slot.product().getOriginPrice();
            if (slot.preferred()) {
                preferredCount++;
            }
            if (slot.stay()) {
                nightMask |= slot.nightMask();
                for (int k = 0; k < slot.nightCount(); k++) {
                    stayByNight[slot.day() + k] = slot;
                }
            } else {
                List<Slot> list = activitiesByDay.get(slot.day());
                list.add(slot);
                list.sort(Comparator.comparing(s -> s.busy().get(0).start()));
            }
        }

        private void unapply(Slot slot) {
            chosen.remove(chosen.size() - 1);
            countRequired(slot, -1);
            countPreferences(slot, -1);
            urgencySum -= slot.urgency();
            totalPrice -= slot.product().getTransferPrice();
            totalOrigin -= slot.product().getOriginPrice();
            if (slot.preferred()) {
                preferredCount--;
            }
            if (slot.stay()) {
                nightMask &= ~slot.nightMask();
                for (int k = 0; k < slot.nightCount(); k++) {
                    stayByNight[slot.day() + k] = null;
                }
            } else {
                activitiesByDay.get(slot.day()).remove(slot);
            }
        }

        private int[] affectedDays(Slot slot) {
            if (!slot.stay()) {
                return new int[]{slot.day()};
            }
            // 숙박은 체크인한 날 저녁 ~ 체크아웃한 날 아침까지 이동 경로에 들어간다
            int[] result = new int[slot.nightCount() + 1];
            for (int i = 0; i <= slot.nightCount(); i++) {
                result[i] = slot.day() + i;
            }
            return result;
        }

        /** d일차 이동 경로: 전날 숙소 → 체험들(시간순) → 그날 숙소. 직선거리 합. */
        private double computeDayKm(int d) {
            double km = 0;
            Product prev = d > 0 && d - 1 < nights && stayByNight[d - 1] != null ? stayByNight[d - 1].product() : null;
            for (Slot activity : activitiesByDay.get(d)) {
                Product cur = activity.product();
                if (prev != null) {
                    km += Geo.haversineKm(prev.getLat(), prev.getLng(), cur.getLat(), cur.getLng());
                }
                prev = cur;
            }
            Product evening = d < nights && stayByNight[d] != null ? stayByNight[d].product() : null;
            if (evening != null && prev != null && evening != prev) {
                km += Geo.haversineKm(prev.getLat(), prev.getLng(), evening.getLat(), evening.getLng());
            }
            return km;
        }

        private void countRequired(Slot slot, int delta) {
            for (int g = 0; g < requiredHits.length; g++) {
                if ((slot.requiredMask() & (1 << g)) != 0) {
                    requiredHits[g] += delta;
                }
            }
        }

        private void countPreferences(Slot slot, int delta) {
            for (int g = 0; g < preferenceHits.length; g++) {
                if ((slot.preferenceMask() & (1 << g)) != 0) {
                    preferenceHits[g] += delta;
                }
            }
        }

        /** 요청한 서로 다른 선호 태그 중 코스가 하나라도 채운 비율. 선호 묶음이 없으면 null */
        private Double preferenceCoverage() {
            if (preferenceHits.length == 0) {
                return null;
            }
            int covered = 0;
            for (int hits : preferenceHits) {
                if (hits > 0) {
                    covered++;
                }
            }
            return (double) covered / preferenceHits.length;
        }

        /** 꼭 할 활동을 모두 담았고, 모든 밤에 숙소가 필요하면 모든 밤을 채웠는지. */
        private boolean meetsMusts() {
            for (int hits : requiredHits) {
                if (hits == 0) {
                    return false;
                }
            }
            return !input.allNights() || Long.bitCount(nightMask) == nights;
        }

        private void evaluate() {
            if (!meetsMusts()) {
                return;
            }
            double totalKm = 0;
            for (double km : dayKm) {
                totalKm += km;
            }
            double travelMinutes = Geo.estimateMinutes(totalKm, props.detourFactor(), props.travelSpeedKmh());
            Double preferenceRatio = input.hasPreferences() ? (double) preferredCount / chosen.size() : null;
            int activityDays = 0;
            for (List<Slot> activities : activitiesByDay) {
                if (!activities.isEmpty()) {
                    activityDays++;
                }
            }
            CourseMetrics metrics = new CourseMetrics(totalPrice, totalOrigin, input.budget(), nights,
                    Long.bitCount(nightMask), days, activityDays, chosen.size(), travelMinutes / days, preferenceRatio,
                    input.today() == null ? null : urgencySum / chosen.size(), preferenceCoverage());
            double score = scorer.score(metrics);

            if (top.size() >= props.topK() && score <= top.peek().score()) {
                return;
            }
            List<Product> products = chosen.stream().map(Slot::product).toList();
            top.add(new CourseCandidate(input.tripStart(), input.tripEnd(), products, metrics, score));
            if (top.size() > props.topK()) {
                top.poll();
            }
        }

        List<CourseCandidate> sortedResults() {
            List<CourseCandidate> list = new ArrayList<>(top);
            list.sort(Comparator.comparingDouble(CourseCandidate::score).reversed());
            return list;
        }
    }
}
