package com.tripit.course;

import static com.tripit.support.TestFixtures.activity;
import static com.tripit.support.TestFixtures.stay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tripit.ai.parse.ConditionValidator;
import com.tripit.ai.reason.ReasonService;
import com.tripit.common.error.InvalidRequestException;
import com.tripit.common.error.NotFoundException;
import com.tripit.condition.CourseConditions;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.CourseItemDto;
import com.tripit.course.dto.RecommendResponse;
import com.tripit.course.edit.CourseEditParser;
import com.tripit.course.edit.CourseEditRequest;
import com.tripit.course.edit.CourseEditResponse;
import com.tripit.course.edit.CourseEditService;
import com.tripit.course.engine.CombinationEngine;
import com.tripit.course.engine.CourseScorer;
import com.tripit.course.product.Product;
import com.tripit.support.TestFixtures;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

/** "숙소만 더 싼 걸로"처럼 말로 코스를 고친다. LLM과 외부 API는 부르지 않는다. */
class CourseEditServiceTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);
    private static final LocalDate DAY2 = DAY1.plusDays(1);

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-11T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    private final CourseProperties props = CourseProperties.defaults();
    private final CandidateFilter filter = mock(CandidateFilter.class);
    private final CombinationEngine engine = new CombinationEngine(props, new CourseScorer(props.score()));
    private final CourseRecommendService service = new CourseRecommendService(
            filter, engine, TestFixtures.verifier(TestFixtures.NO_ROUTE_API, props, engine),
            TestFixtures.filler(TestFixtures.NO_PLACE_API, engine),
            TestFixtures.scheduleTravel(TestFixtures.NO_ROUTE_API, props),
            new ConditionValidator(TestFixtures.REGIONS, props.maxTripNights()), TestFixtures.PREFERENCE_TAGS,
            TestFixtures.store(), props, clock, new SearchReportStore());
    private final ReasonService reasons = mock(ReasonService.class);
    private final CourseEditService editor = new CourseEditService(new CourseEditParser(TestFixtures.PREFERENCE_TAGS),
            service, TestFixtures.PREFERENCE_TAGS, reasons);

    private final Product expensive = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 200_000, 400_000);
    private final Product cheap = stay(DAY1.atTime(15, 0), DAY2.atTime(11, 0), 90_000, 120_000);
    private final Product surf = activity(DAY2.atTime(13, 0), DAY2.atTime(15, 0), 30_000, 60_000);
    private final Product aquarium = activity(DAY2.atTime(13, 0), DAY2.atTime(15, 0), 40_000, 50_000);

    private RecommendResponse recommend() {
        surf.setTitle("강릉 경포 서핑 강습");
        surf.setTags(List.of("바다"));
        aquarium.setTitle("강릉 경포 아쿠아리움 입장권");
        aquarium.setTags(List.of("실내", "아이랑"));
        when(filter.isCurrent(any())).thenReturn(true);
        when(filter.searchRegions(any())).thenReturn(List.of("GANGNEUNG"));
        when(filter.findCandidates(any(), anyString())).thenReturn(List.of(expensive, cheap, surf, aquarium));
        when(reasons.replaceReason(anyString(), any())).thenReturn("이유");
        return service.recommend(new CourseConditions(DAY1, DAY2, 2, 500_000, "GANGNEUNG", List.of(), List.of(), 0));
    }

    private static CourseDto withItem(RecommendResponse response, long productId) {
        return response.courses().stream()
                .filter(c -> c.items().stream().anyMatch(i -> i.productId() == productId))
                .findFirst().orElseThrow();
    }

    @Test
    void 숙소만_더_싼_것으로_바꾼다() {
        RecommendResponse response = recommend();
        CourseDto before = withItem(response, expensive.getId());

        CourseEditResponse edited = editor.edit(new CourseEditRequest(response.requestId(), 1,
                before.rank() + "번 코스에서 숙소만 더 싼 걸로", null), null);

        assertThat(edited.rank()).isEqualTo(before.rank());
        assertThat(edited.replacedProductId()).isEqualTo(expensive.getId());
        assertThat(edited.course().items()).extracting(CourseItemDto::productId).contains(cheap.getId())
                .doesNotContain(expensive.getId());
        assertThat(edited.course().totalPrice()).isLessThan(before.totalPrice());
        // 고친 코스도 원래 자리의 목적을 그대로 단다
        assertThat(response.courses()).extracting(CourseDto::purposeLabel)
                .containsExactly("종합 추천", "가성비 코스", "이동 최소 코스").first();
        assertThat(edited.course().purposeLabel()).isEqualTo(before.purposeLabel());
        assertThat(edited.message()).startsWith(before.rank() + "번 코스의 숙박권을").contains("200,000원 → 90,000원");
        // 바꾼 코스를 보관해서 이어서 저장하거나 또 고칠 수 있다
        assertThat(service.findSession(response.requestId()).orElseThrow().response().courses())
                .filteredOn(c -> c.rank() == before.rank()).first()
                .extracting(c -> c.items().stream().map(CourseItemDto::productId).toList())
                .asList().contains(cheap.getId());
    }

    @Test
    void 숙소는_두고_싫다는_활동만_다른_것으로_바꾼다() {
        RecommendResponse response = recommend();
        CourseDto before = withItem(response, surf.getId());
        long stayId = before.items().stream().filter(i -> i.type().isStay()).findFirst().orElseThrow().productId();

        CourseEditResponse edited = editor.edit(new CourseEditRequest(response.requestId(), before.rank(),
                "숙소는 마음에 드는데 서핑은 하기 싫어. 다른 걸로 바꿔줘", null), null);

        assertThat(edited.action()).isEqualTo("REPLACE");
        assertThat(edited.replacedProductId()).isEqualTo(surf.getId());
        assertThat(edited.course().items()).extracting(CourseItemDto::productId)
                .contains(stayId, aquarium.getId()).doesNotContain(surf.getId());
    }

    @Test
    void 싫다는_활동이_코스에_없으면_다른_매물을_바꾸지_않는다() {
        RecommendResponse response = recommend();
        CourseDto before = withItem(response, aquarium.getId());

        assertThatThrownBy(() -> editor.edit(new CourseEditRequest(response.requestId(), before.rank(),
                "요트는 하기 싫어", null), null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("요트 일정이 없어요");
    }

    @Test
    void 말한_활동을_뺀다() {
        RecommendResponse response = recommend();
        CourseDto before = withItem(response, surf.getId());

        CourseEditResponse edited = editor.edit(new CourseEditRequest(response.requestId(), before.rank(), "서핑은 빼줘", null), null);

        assertThat(edited.action()).isEqualTo("REMOVE");
        assertThat(edited.course().items()).hasSize(before.items().size() - 1)
                .extracting(CourseItemDto::productId).doesNotContain(surf.getId());
        assertThat(edited.message()).contains("「강릉 경포 서핑 강습」을 뺐어요");
        assertThat(edited.course().totalPrice()).isEqualTo(before.totalPrice() - 30_000);
    }

    @Test
    void 매물_이름을_말하면_그_매물을_뺀다() {
        RecommendResponse response = recommend();
        CourseDto before = withItem(response, surf.getId());
        long other = before.items().stream().filter(i -> !i.type().isStay() && i.productId() != surf.getId())
                .findFirst().map(CourseItemDto::productId).orElse(-1L);

        CourseEditResponse edited = editor.edit(new CourseEditRequest(response.requestId(), before.rank(), "경포 서핑은 빼줘", null), null);

        assertThat(edited.replacedProductId()).isEqualTo(surf.getId());
        assertThat(edited.course().items()).extracting(CourseItemDto::productId).doesNotContain(surf.getId());
        if (other > 0) {
            assertThat(edited.course().items()).extracting(CourseItemDto::productId).contains(other);
        }
    }

    @Test
    void 남은_예산으로_겹치지_않는_체험을_하나_더한다() {
        RecommendResponse response = recommend();
        CourseDto before = withItem(response, surf.getId());
        Product night = activity(DAY2.atTime(17, 0), DAY2.atTime(19, 0), 25_000, 40_000);
        night.setTitle("강릉 해안 야경 전망대 체험");
        when(filter.findCandidates(any(), anyString())).thenReturn(List.of(expensive, cheap, surf, aquarium, night));

        CourseEditResponse edited = editor.edit(new CourseEditRequest(response.requestId(), before.rank(),
                "그럼 남은 예산으로 체험 하나 더 넣을 수 있어?", null), null);

        assertThat(edited.action()).isEqualTo("ADD");
        assertThat(edited.course().items()).hasSize(before.items().size() + 1)
                .extracting(CourseItemDto::productId).contains(surf.getId(), night.getId());
        assertThat(edited.message()).contains("더했어요").contains("+25,000원").contains("남은 예산");
    }

    @Test
    void 이동을_줄여_달라면_가장_먼_낮_일정을_가까운_것으로_바꾼다() {
        surf.setLat(surf.getLat() + 0.15); // 약 17km 떨어진 곳
        RecommendResponse response = recommend();
        CourseDto before = withItem(response, surf.getId());

        CourseEditResponse edited = editor.edit(new CourseEditRequest(response.requestId(), before.rank(), "이동 좀 줄여줘", null), null);

        assertThat(edited.action()).isEqualTo("CLOSER");
        assertThat(edited.replacedProductId()).isEqualTo(surf.getId());
        assertThat(edited.course().items()).extracting(CourseItemDto::productId).contains(aquarium.getId());
    }

    @Test
    void 여행_스타일을_바꾸라면_화면이_다시_찾도록_스타일만_돌려준다() {
        RecommendResponse response = recommend();

        CourseEditResponse edited = editor.edit(new CourseEditRequest(response.requestId(), 1, "휴양 스타일로 바꿔줘", null), null);

        assertThat(edited.action()).isEqualTo("STYLE");
        assertThat(edited.travelStyle()).isEqualTo("REST");
        assertThat(edited.course()).isNull();
    }

    @Test
    void 체험을_원하는_취향의_매물로_바꾼다() {
        RecommendResponse response = recommend();
        CourseDto before = withItem(response, surf.getId());

        CourseEditResponse edited = editor.edit(new CourseEditRequest(response.requestId(), before.rank(),
                "체험은 실내로 바꿔줘", null), null);

        assertThat(edited.replacedProductId()).isEqualTo(surf.getId());
        assertThat(edited.course().items()).extracting(CourseItemDto::productId).contains(aquarium.getId());
    }

    @Test
    void 조건에_맞는_매물이_없으면_이유를_알린다() {
        RecommendResponse response = recommend();
        CourseDto before = withItem(response, cheap.getId());

        assertThatThrownBy(() -> editor.edit(new CourseEditRequest(response.requestId(), before.rank(),
                "숙소 더 싼 걸로", List.of(expensive.getId())), null))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("더 싼 매물이 같은 날에 없어요");
    }

    @Test
    void 알아듣지_못한_말과_없는_코스는_입력_오류다() {
        RecommendResponse response = recommend();

        assertThatThrownBy(() -> editor.edit(new CourseEditRequest(response.requestId(), 1, "좋네요", null), null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("예:");
        assertThatThrownBy(() -> editor.edit(new CourseEditRequest(response.requestId(), 9, "숙소 더 싸게", null), null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("9번 코스가 없어요");
    }
}
