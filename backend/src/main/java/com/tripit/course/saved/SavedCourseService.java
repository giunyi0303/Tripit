package com.tripit.course.saved;

import com.tripit.ai.reason.ReasonService;
import com.tripit.common.error.NotFoundException;
import com.tripit.course.cache.RecommendResultStore;
import com.tripit.course.cache.RecommendSession;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.product.ProductStatus;
import com.tripit.course.saved.SavedCourseDetail.Availability;
import com.tripit.region.Region;
import com.tripit.region.RegionRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 추천 코스 저장과 조회.
 *
 * <p>저장할 때의 가격과 매물 version을 함께 남기고, 조회할 때 지금 매물과 비교해 바뀐 매물을 알려준다.
 */
@Service
public class SavedCourseService {

    private final SavedCourseMapper mapper;
    private final RecommendResultStore recommendStore;
    private final ReasonService reasonService;
    private final RegionRegistry regions;
    private final Clock clock;

    public SavedCourseService(SavedCourseMapper mapper, RecommendResultStore recommendStore, ReasonService reasonService,
                              RegionRegistry regions, Clock clock) {
        this.mapper = mapper;
        this.recommendStore = recommendStore;
        this.reasonService = reasonService;
        this.regions = regions;
        this.clock = clock;
    }

    @Transactional
    public long save(SaveCourseRequest request, long memberId) {
        RecommendSession session = recommendStore.findSession(request.requestId()).orElseThrow(this::resultNotFound);
        CourseDto course = session.response().courses().stream()
                .filter(c -> c.rank() == request.rank())
                .findFirst()
                .orElseThrow(this::resultNotFound);

        SavedCourse row = SavedCourse.builder()
                .memberId(memberId)
                .title(title(course))
                .startDate(course.startDate())
                .endDate(course.endDate())
                .people(session.conditions().people())
                .budget(session.conditions().budget())
                .totalPrice(course.totalPrice())
                .score(BigDecimal.valueOf(course.score()))
                .reason(reasonService.reasonOf(session, course))
                .fallback(session.response().fallback())
                .createdAt(nowUtc())
                .build();
        mapper.insertCourse(row);
        mapper.insertItems(row.getId(), course.items());
        if (!course.fillers().isEmpty()) {
            mapper.insertFillers(row.getId(), course.fillers());
        }
        return row.getId();
    }

    @Transactional(readOnly = true)
    public List<SavedCourseSummary> findMine(long memberId) {
        return mapper.findByMemberId(memberId, ProductStatus.ON_SALE, nowUtc()).stream()
                .map(c -> new SavedCourseSummary(c.getId(), c.getTitle(), c.getStartDate(), c.getEndDate(), c.getPeople(),
                        c.getTotalPrice(), c.getItemCount(), c.getChangedItemCount(), toLocal(c.getCreatedAt())))
                .toList();
    }

    @Transactional(readOnly = true)
    public SavedCourseDetail findDetail(long id, long memberId) {
        SavedCourse c = mapper.findByIdAndMemberId(id, memberId);
        if (c == null) {
            throw courseNotFound();
        }
        List<SavedCourseDetail.Item> items = mapper.findItems(id, ProductStatus.ON_SALE, nowUtc()).stream()
                .map(i -> new SavedCourseDetail.Item(i.getProductId(), i.getType(), i.getTitle(),
                        toLocal(i.getStartAt()), toLocal(i.getEndAt()), i.getPriceSnapshot(), i.getCurrentPrice(),
                        availability(i), i.getDayNo(), i.getSeq()))
                .toList();
        return new SavedCourseDetail(c.getId(), c.getTitle(), c.getStartDate(), c.getEndDate(), c.getPeople(),
                c.getBudget(), c.getTotalPrice(), c.getReason(), toLocal(c.getCreatedAt()), items, mapper.findFillers(id));
    }

    @Transactional
    public void delete(long id, long memberId) {
        if (mapper.deleteByIdAndMemberId(id, memberId) == 0) {
            throw courseNotFound();
        }
    }

    private static Availability availability(SavedCourseItem item) {
        if (!item.isSellable()) {
            return Availability.ENDED;
        }
        return item.getCurrentVersion() == item.getProductVersion() ? Availability.ON_SALE : Availability.CHANGED;
    }

    /** 예: "강릉 1박 2일", "부산 당일 여행". */
    private String title(CourseDto course) {
        String region = regions.find(course.region()).map(Region::name).orElse(course.region());
        long nights = ChronoUnit.DAYS.between(course.startDate(), course.endDate());
        return region + (nights == 0 ? " 당일 여행" : " %d박 %d일".formatted(nights, nights + 1));
    }

    private NotFoundException resultNotFound() {
        return new NotFoundException("RECOMMEND_RESULT_NOT_FOUND", "추천 결과가 없거나 만료되었습니다. 다시 추천받아 주세요.");
    }

    /** 다른 회원의 코스도 같은 응답을 준다. 코스가 있는지 알려주지 않기 위해서다. */
    private static NotFoundException courseNotFound() {
        return new NotFoundException("COURSE_NOT_FOUND", "저장한 코스를 찾을 수 없습니다.");
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }

    private LocalDateTime toLocal(LocalDateTime utc) {
        return utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(clock.getZone()).toLocalDateTime();
    }
}
