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
    static final String EXAMPLE = "예: \"2번 코스에서 숙소만 더 싼 걸로\", \"체험은 실내로 바꿔줘\"";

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
        CourseItemDto item = pick(course, edit);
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
    private CourseItemDto pick(CourseDto course, CourseEdit edit) {
        boolean onlyCheaper = edit.cheaper() && edit.wanted().isEmpty() && edit.unwanted().isEmpty();
        List<CourseItemDto> items = course.items().stream()
                .filter(i -> edit.target() != null ? i.type().isStay() == edit.target().isStay() : onlyCheaper || !i.type().isStay())
                .sorted(Comparator.comparing(i -> i.type() != edit.target()))
                .toList();
        if (items.isEmpty()) {
            throw new InvalidRequestException(course.rank() + "번 코스에 "
                    + (edit.target() == null ? "바꿀 낮 일정이" : edit.target().isStay() ? "숙박권이" : "낮 일정(체험권, 이용권)이")
                    + " 없어요.");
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
    static String ro(String word) {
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
