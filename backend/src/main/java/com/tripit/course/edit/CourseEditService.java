package com.tripit.course.edit;

import com.tripit.ai.reason.ReasonService;
import com.tripit.common.error.InvalidRequestException;
import com.tripit.common.error.NotFoundException;
import com.tripit.condition.PreferenceTagRegistry;
import com.tripit.condition.ProductType;
import com.tripit.course.CourseRecommendService;
import com.tripit.course.cache.RecommendSession;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.CourseItemDto;
import com.tripit.course.product.Product;
import com.tripit.course.engine.Geo;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * 추천 코스를 말로 고친다. 문장을 규칙으로 읽고, 매물 바꾸기(조합 엔진의 replace)에 조건을 걸어 다시 찾는다.
 * LLM과 외부 API는 부르지 않는다 (이동시간 검증만 매물 바꾸기와 같이 한다).
 */
@Service
public class CourseEditService {

    private static final Map<ProductType, String> TYPE_NAMES =
            Map.of(ProductType.STAY, "숙박권", ProductType.EXPERIENCE, "체험권", ProductType.TICKET, "이용권");
    static final String EXAMPLE = "예: \"2번 코스에서 숙소만 더 싼 걸로\", \"서핑은 빼줘\", \"남은 예산으로 체험 하나 더\", \"이동 좀 줄여줘\"";
    private static final Map<String, String> STYLE_NAMES = Map.of("VALUE", "가성비", "REST", "휴양", "ACTIVE", "액티비티");

    private final CourseEditParser parser;
    private final CourseRecommendService recommendService;
    private final PreferenceTagRegistry preferenceTags;
    private final ReasonService reasonService;

    public CourseEditService(CourseEditParser parser, CourseRecommendService recommendService,
                             PreferenceTagRegistry preferenceTags, ReasonService reasonService) {
        this.reasonService = reasonService;
        this.parser = parser;
        this.recommendService = recommendService;
        this.preferenceTags = preferenceTags;
    }

    /** 문장을 읽어 코스를 고친다. 바꿀 수 없으면 REPLACEMENT_NOT_FOUND와 이유를 알린다. */
    public CourseEditResponse edit(CourseEditRequest request, Long memberId) {
        CourseEdit edit = parse(request.sentence());
        RecommendSession session = recommendService.findSession(request.requestId()).orElseThrow(
                () -> new NotFoundException("RECOMMEND_RESULT_NOT_FOUND", "추천 결과가 만료되었습니다. 다시 추천받아 주세요."));
        int rank = edit.rank() != null ? edit.rank() : request.rank();
        CourseDto course = session.response().courses().stream().filter(c -> c.rank() == rank).findFirst()
                .orElseThrow(() -> new InvalidRequestException(rank + "번 코스가 없어요."));
        Long anchor = session.anchorProductId();
        switch (edit.action()) {
            case STYLE -> {
                return new CourseEditResponse(rank, null, "여행 스타일을 '" + STYLE_NAMES.get(edit.travelStyle())
                        + "'으로 바꿔 다시 찾을게요.", null, null, edit.action().name(), edit.travelStyle());
            }
            case REMOVE -> {
                return remove(request, rank, course, edit, anchor, memberId);
            }
            case ADD -> {
                return add(request, rank, course, edit, session.conditions().budget(), memberId);
            }
            case CLOSER -> {
                return closer(request, rank, course, edit, anchor, memberId);
            }
            default -> {
                // 바꾸기는 아래에서
            }
        }
        CourseItemDto item = named(course, request.sentence(), edit, anchor).orElseGet(() -> pick(course, edit, anchor));
        Predicate<Product> allowed = allowed(edit, item);
        CourseDto changed;
        try {
            changed = recommendService.replaceItem(request.requestId(), rank, item.productId(), request.excluded(), memberId, allowed);
        } catch (NotFoundException e) {
            if ("REPLACEMENT_NOT_FOUND".equals(e.code())) {
                throw new NotFoundException("REPLACEMENT_NOT_FOUND",
                        "「" + item.title() + "」 대신 " + describe(edit) + " 매물이 같은 날에 없어요.");
            }
            throw e;
        }
        return new CourseEditResponse(rank, item.productId(), message(course, changed), changed,
                reasonService.replaceReason(request.requestId(), changed));
    }

    private CourseEditResponse remove(CourseEditRequest request, int rank, CourseDto course, CourseEdit edit, Long anchor,
                                      Long memberId) {
        if (course.items().size() < 2) {
            throw new InvalidRequestException(rank + "번 코스에는 매물이 하나뿐이라 뺄 수 없어요.");
        }
        CourseItemDto item = named(course, request.sentence(), edit, anchor).orElseGet(() -> pickAny(course, edit, anchor));
        Set<Long> keep = course.items().stream().map(CourseItemDto::productId).filter(id -> !id.equals(item.productId()))
                .collect(Collectors.toSet());
        CourseDto changed;
        try {
            changed = recommendService.recompose(request.requestId(), rank, keep, false, p -> false, memberId);
        } catch (NotFoundException e) {
            throw notPossible(e, "「" + item.title() + "」을 빼면 코스 조건(매일 밤 숙소, 꼭 할 활동 등)을 지킬 수 없어요.");
        }
        String message = String.format("%d번 코스에서 「%s」%s 뺐어요 (코스 %,d원 → %,d원)", rank, item.title(),
                eul(item.title()), course.totalPrice(), changed.totalPrice());
        return new CourseEditResponse(rank, item.productId(), message, changed,
                reasonService.replaceReason(request.requestId(), changed), edit.action().name(), null);
    }

    private CourseEditResponse add(CourseEditRequest request, int rank, CourseDto course, CourseEdit edit, Integer budget,
                                   Long memberId) {
        Set<Long> keep = course.items().stream().map(CourseItemDto::productId).collect(Collectors.toSet());
        Predicate<Product> allowed = p -> (edit.target() == null || p.getType() == edit.target()
                || (!edit.target().isStay() && !p.getType().isStay()))
                && (edit.target() != null || !p.getType().isStay())
                && edit.wanted().stream().allMatch(tag -> p.matches(tag, preferenceTags))
                && edit.unwanted().stream().noneMatch(tag -> p.matches(tag, preferenceTags))
                && request.excluded().stream().noneMatch(id -> id.equals(p.getId()));
        CourseDto changed;
        String left = budget == null ? "" : String.format("남은 예산 %,d원으로 ", budget - course.totalPrice());
        try {
            changed = recommendService.recompose(request.requestId(), rank, keep, true, allowed, memberId);
        } catch (NotFoundException e) {
            throw notPossible(e, left + "같은 날 일정과 겹치지 않게 더 넣을 수 있는 " + describe(edit) + " 매물이 없어요.");
        }
        CourseItemDto added = changed.items().stream().filter(i -> !keep.contains(i.productId())).findFirst().orElseThrow();
        String message = String.format("%d번 코스에 「%s」%s 더했어요 (+%,d원, 코스 %,d원 → %,d원%s)", rank, added.title(),
                eul(added.title()), added.price(), course.totalPrice(), changed.totalPrice(),
                budget == null ? "" : String.format(", 남은 예산 %,d원", budget - changed.totalPrice()));
        return new CourseEditResponse(rank, null, message, changed,
                reasonService.replaceReason(request.requestId(), changed), edit.action().name(), null);
    }

    /** 다른 매물들의 가운데에서 가장 먼 낮 일정을 그보다 가까운 매물로 바꾼다. */
    private CourseEditResponse closer(CourseEditRequest request, int rank, CourseDto course, CourseEdit edit, Long anchor,
                                      Long memberId) {
        List<CourseItemDto> movable = course.items().stream()
                .filter(i -> !i.type().isStay() && !i.productId().equals(anchor) && !edit.locked().contains(i.type()))
                .toList();
        if (movable.isEmpty() || course.items().size() < 2) {
            throw new InvalidRequestException(rank + "번 코스에는 더 가까운 곳으로 바꿀 낮 일정이 없어요.");
        }
        CourseItemDto far = movable.stream().max(Comparator.comparingDouble(i -> distanceToOthers(course, i))).orElseThrow();
        double lat = course.items().stream().filter(i -> i != far).mapToDouble(CourseItemDto::lat).average().orElse(far.lat());
        double lng = course.items().stream().filter(i -> i != far).mapToDouble(CourseItemDto::lng).average().orElse(far.lng());
        double now = Geo.haversineKm(lat, lng, far.lat(), far.lng());
        Predicate<Product> allowed = p -> !p.getType().isStay() && Geo.haversineKm(lat, lng, p.getLat(), p.getLng()) < now
                && edit.unwanted().stream().noneMatch(tag -> p.matches(tag, preferenceTags));
        CourseDto changed;
        try {
            changed = recommendService.replaceItem(request.requestId(), rank, far.productId(), request.excluded(), memberId, allowed);
        } catch (NotFoundException e) {
            throw notPossible(e, "「" + far.title() + "」보다 가까운 곳에 같은 날 넣을 수 있는 매물이 없어요.");
        }
        return new CourseEditResponse(rank, far.productId(), message(course, changed) + " 이동이 더 짧은 곳이에요.", changed,
                reasonService.replaceReason(request.requestId(), changed), edit.action().name(), null);
    }

    private static double distanceToOthers(CourseDto course, CourseItemDto item) {
        return course.items().stream().filter(i -> i != item)
                .mapToDouble(i -> Geo.haversineKm(i.lat(), i.lng(), item.lat(), item.lng())).average().orElse(0);
    }

    private static NotFoundException notPossible(NotFoundException e, String message) {
        return "REPLACEMENT_NOT_FOUND".equals(e.code()) ? new NotFoundException("REPLACEMENT_NOT_FOUND", message) : e;
    }

    /** 받침이 있으면 "을", 없으면 "를". 숫자로 끝나면 읽는 소리로 본다 ("2인" → 을) */
    static String eul(String word) {
        char last = word.charAt(word.length() - 1);
        if (Character.isDigit(last)) {
            return "2459".indexOf(last) >= 0 ? "를" : "을"; // 이, 사, 오, 구는 받침이 없다
        }
        if (last < '가' || last > '힣') {
            return "을(를)";
        }
        return (last - '가') % 28 == 0 ? "를" : "을";
    }

    /** 뺄 매물: 말한 활동·취향과 맞는 매물, 말한 유형, 없으면 낮 일정 중 가장 비싼 것. 중심 매물과 마음에 든다고 한 유형은 빼지 않는다. */
    /** 이름으로 고르지 않는 낱말. 지역 이름은 매물 이름의 첫 낱말이라 따로 뺀다 */
    private static final Set<String> GENERIC_WORDS = Set.of("입장권", "이용권", "체험", "체험권", "투어", "클래스", "숙소", "호텔",
            "펜션", "리조트", "티켓", "코스", "패키지", "강습");

    /**
     * 문장에 코스 매물 이름의 낱말("조각공원은 빼줘", "레일바이크 말고")이 있으면 그 매물. 겹치는 낱말이 가장 많은 것을 고른다.
     * 지역 이름(첫 낱말), 숫자가 든 낱말, 유형을 뜻하는 낱말은 보지 않는다.
     */
    private static java.util.Optional<CourseItemDto> named(CourseDto course, String sentence, CourseEdit edit, Long anchor) {
        String text = sentence.replace(" ", "");
        return course.items().stream()
                .filter(i -> !i.productId().equals(anchor) && !edit.locked().contains(i.type()))
                .map(i -> java.util.Map.entry(i, java.util.Arrays.stream(i.title().split("\\s+")).skip(1)
                        .filter(w -> w.length() >= 2 && w.chars().noneMatch(Character::isDigit) && !GENERIC_WORDS.contains(w))
                        .filter(text::contains).count()))
                .filter(e -> e.getValue() > 0)
                .max(Comparator.comparingLong(java.util.Map.Entry<CourseItemDto, Long>::getValue))
                .map(java.util.Map.Entry::getKey);
    }

    private CourseItemDto pickAny(CourseDto course, CourseEdit edit, Long anchor) {
        List<CourseItemDto> items = course.items().stream()
                .filter(i -> !i.productId().equals(anchor) && !edit.locked().contains(i.type()))
                .toList();
        List<CourseItemDto> matched = items.stream()
                .filter(i -> edit.unwanted().stream().anyMatch(tag -> i.tags().contains(tag) || preferenceTags.matches(tag, i.title())))
                .toList();
        if (!edit.unwanted().isEmpty() && matched.isEmpty()) {
            throw new InvalidRequestException(course.rank() + "번 코스에 " + String.join(", ", edit.unwanted()) + " 매물이 없어요.");
        }
        List<CourseItemDto> pool = !matched.isEmpty() ? matched
                : edit.target() != null ? items.stream().filter(i -> i.type() == edit.target()).toList()
                : items.stream().filter(i -> !i.type().isStay()).toList();
        return pool.stream().max(Comparator.comparingInt(CourseItemDto::price))
                .orElseThrow(() -> new InvalidRequestException(course.rank() + "번 코스에 뺄 수 있는 매물이 없어요."));
    }

    CourseEdit parse(String sentence) {
        CourseEdit edit = parser.parse(sentence);
        if (!edit.understood()) {
            throw new InvalidRequestException("무엇을 어떻게 바꿀지 알 수 없어요. " + EXAMPLE);
        }
        return edit;
    }

    /**
     * 바꿀 매물. 숙소를 말했으면 숙박권에서, 체험·이용권을 말했으면 낮 일정(체험권·이용권)에서 말한 유형을 먼저 고른다.
     * 유형을 말하지 않았으면 낮 일정에서 고른다(취향은 보통 낮 일정 이야기다). 더 싸게만 말했으면 모든 매물에서 고른다.
     * 이미 원하는 취향인 매물은 피하고, 더 싸게라면 가장 비싼 것을 고른다.
     */
    private CourseItemDto pick(CourseDto course, CourseEdit edit, Long anchor) {
        boolean onlyCheaper = edit.cheaper() && edit.wanted().isEmpty() && edit.unwanted().isEmpty();
        List<CourseItemDto> items = course.items().stream()
                .filter(i -> !i.productId().equals(anchor) && !edit.locked().contains(i.type()))
                .filter(i -> edit.target() != null ? i.type().isStay() == edit.target().isStay() : onlyCheaper || !i.type().isStay())
                .sorted(Comparator.comparing(i -> i.type() != edit.target()))
                .toList();
        if (items.isEmpty()) {
            throw new InvalidRequestException(course.rank() + "번 코스에 "
                    + (edit.target() == null ? "바꿀 낮 일정이" : edit.target().isStay() ? "숙박권이" : "낮 일정(체험권, 이용권)이")
                    + " 없어요.");
        }
        // "서핑은 싫어"처럼 활동을 콕 집었는데 코스에 그 활동이 없으면 다른 매물을 바꾸지 않는다
        List<String> namedActivities = edit.unwanted().stream().filter(preferenceTags::isActivity).toList();
        if (!namedActivities.isEmpty() && items.stream().noneMatch(i -> namedActivities.stream()
                .anyMatch(tag -> i.tags().contains(tag) || preferenceTags.matches(tag, i.title())))) {
            throw new InvalidRequestException(course.rank() + "번 코스에는 " + String.join(", ", namedActivities) + " 일정이 없어요.");
        }
        List<CourseItemDto> notYet = items.stream().filter(i -> !satisfiesTastes(i, edit)).toList();
        List<CourseItemDto> pool = notYet.isEmpty() ? items : notYet;
        if (edit.target() != null && pool.stream().anyMatch(i -> i.type() == edit.target())) {
            pool = pool.stream().filter(i -> i.type() == edit.target()).toList();
        }
        return edit.cheaper() ? pool.stream().max(Comparator.comparingInt(CourseItemDto::price)).orElseThrow() : pool.get(0);
    }

    private boolean satisfiesTastes(CourseItemDto item, CourseEdit edit) {
        if (edit.wanted().isEmpty() && edit.unwanted().isEmpty()) {
            return false;
        }
        Predicate<String> has = tag -> item.tags().contains(tag) || preferenceTags.matches(tag, item.title());
        return edit.wanted().stream().allMatch(has) && edit.unwanted().stream().noneMatch(has);
    }

    private Predicate<Product> allowed(CourseEdit edit, CourseItemDto item) {
        return p -> (edit.target() == null || p.getType().isStay() == edit.target().isStay())
                && (!edit.cheaper() || p.getTransferPrice() < item.price())
                && edit.wanted().stream().allMatch(tag -> p.matches(tag, preferenceTags))
                && edit.unwanted().stream().noneMatch(tag -> p.matches(tag, preferenceTags));
    }

    /** "더 싼 실내" 같은 설명 */
    static String describe(CourseEdit edit) {
        StringBuilder sb = new StringBuilder();
        if (edit.cheaper()) {
            sb.append("더 싼 ");
        }
        edit.unwanted().forEach(tag -> sb.append(tag).append(" 아닌 "));
        edit.wanted().forEach(tag -> sb.append(tag).append(" "));
        String text = sb.toString().trim();
        return text.isEmpty() ? "다른" : text;
    }

    /** 무엇을 무엇으로 바꿨는지 한 문장. */
    public static String message(CourseDto before, CourseDto after) {
        Set<Long> afterIds = after.items().stream().map(CourseItemDto::productId).collect(Collectors.toSet());
        Set<Long> beforeIds = before.items().stream().map(CourseItemDto::productId).collect(Collectors.toSet());
        CourseItemDto removed = before.items().stream().filter(i -> !afterIds.contains(i.productId())).findFirst().orElse(null);
        CourseItemDto added = after.items().stream().filter(i -> !beforeIds.contains(i.productId())).findFirst().orElse(null);
        if (removed == null || added == null) {
            return after.rank() + "번 코스를 고쳤어요.";
        }
        return String.format("%d번 코스의 %s을 「%s」에서 「%s」%s 바꿨어요 (%,d원 → %,d원, 코스 %,d원 → %,d원)",
                after.rank(), TYPE_NAMES.get(removed.type()), removed.title(), added.title(), ro(added.title()),
                removed.price(), added.price(), before.totalPrice(), after.totalPrice());
    }

    /** 받침이 없거나 ㄹ 받침이면 "로", 아니면 "으로". 숫자로 끝나면 읽는 소리로 본다 ("2인" → 으로) */
    public static String ro(String word) {
        char last = word.charAt(word.length() - 1);
        if (Character.isDigit(last)) {
            // 삼, 육, 영만 받침이 ㄹ이 아니다
            return "360".indexOf(last) >= 0 ? "으로" : "로";
        }
        if (last < '가' || last > '힣') {
            return "(으)로";
        }
        int jong = (last - '가') % 28;
        return jong == 0 || jong == 8 ? "로" : "으로";
    }
}
