package com.tripit.course.saved;

import com.tripit.ai.reason.ReasonService;
import com.tripit.common.error.NotFoundException;
import com.tripit.course.cache.RecommendResultStore;
import com.tripit.course.cache.RecommendSession;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.product.ProductStatus;
import com.tripit.course.saved.SavedCourseDetail.Availability;
import com.tripit.course.travel.ScheduleTravel;
import com.tripit.region.Region;
import com.tripit.region.RegionRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    private final ScheduleTravel scheduleTravel;
    private final RegionRegistry regions;
    private final Clock clock;

    public SavedCourseService(SavedCourseMapper mapper, RecommendResultStore recommendStore, ReasonService reasonService,
                              ScheduleTravel scheduleTravel, RegionRegistry regions, Clock clock) {
        this.mapper = mapper;
        this.recommendStore = recommendStore;
        this.reasonService = reasonService;
        this.scheduleTravel = scheduleTravel;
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
                .people(Objects.requireNonNullElse(session.conditions().people(), 0))
                .budget(Objects.requireNonNullElse(session.conditions().budget(), 0))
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

    /** 이동시간을 외부 API로 구할 수 있어 트랜잭션으로 묶지 않는다. */
    public SavedCourseDetail findDetail(long id, long memberId) {
        SavedCourse c = mapper.findByIdAndMemberId(id, memberId);
        if (c == null) {
            throw courseNotFound();
        }
        List<SavedCourseItem> itemRows = mapper.findItems(id, ProductStatus.ON_SALE, nowUtc());
        List<SavedCourseFiller> fillerRows = mapper.findFillers(id);
        Map<Position, ScheduleTravel.Travel> travels = travels(c.getStartDate(), itemRows, fillerRows);
        List<SavedCourseDetail.Item> items = itemRows.stream()
                .map(i -> new SavedCourseDetail.Item(i.getProductId(), i.getType(), i.getTitle(),
                        toLocal(i.getStartAt()), toLocal(i.getEndAt()), i.getPriceSnapshot(), i.getCurrentPrice(),
                        availability(i), i.getDayNo(), i.getSeq(),
                        travels.get(new Position(i.getDayNo(), i.getSeq())).minutes(),
                        travels.get(new Position(i.getDayNo(), i.getSeq())).estimated(), i.getLat(), i.getLng()))
                .toList();
        List<SavedCourseDetail.Filler> fillers = fillerRows.stream()
                .map(f -> new SavedCourseDetail.Filler(f.contentId(), f.contentType(), f.title(), f.lat(), f.lng(), f.dayNo(),
                        f.seq(), travels.get(new Position(f.dayNo(), f.seq())).minutes(),
                        travels.get(new Position(f.dayNo(), f.seq())).estimated()))
                .toList();
        return new SavedCourseDetail(c.getId(), c.getTitle(), c.getStartDate(), c.getEndDate(), c.getPeople(),
                c.getBudget(), c.getTotalPrice(), c.getReason(), toLocal(c.getCreatedAt()), items, fillers);
    }

    /** 코스 안의 위치. 매물과 주변 장소가 순번을 나눠 쓰므로 겹치지 않는다. */
    private record Position(int dayNo, int seq) {
    }

    private Map<Position, ScheduleTravel.Travel> travels(LocalDate startDate, List<SavedCourseItem> items,
                                                         List<SavedCourseFiller> fillers) {
        Map<Position, ScheduleTravel.Stop> stops = new HashMap<>();
        for (SavedCourseItem i : items) {
            boolean stay = i.getType().isStay();
            stops.put(new Position(i.getDayNo(), i.getSeq()), new ScheduleTravel.Stop(i.getDayNo(), i.getLat(), i.getLng(), true,
                    stay ? toLocal(i.getStartAt()).toLocalDate() : null, stay ? toLocal(i.getEndAt()).toLocalDate() : null));
        }
        for (SavedCourseFiller f : fillers) {
            stops.put(new Position(f.dayNo(), f.seq()), ScheduleTravel.Stop.place(f.dayNo(), f.lat(), f.lng()));
        }
        List<Position> order = stops.keySet().stream()
                .sorted(Comparator.comparingInt(Position::dayNo).thenComparingInt(Position::seq))
                .toList();
        List<ScheduleTravel.Travel> travels = scheduleTravel.fromPrevious(startDate, order.stream().map(stops::get).toList(), true);
        Map<Position, ScheduleTravel.Travel> result = new HashMap<>();
        for (int i = 0; i < order.size(); i++) {
            result.put(order.get(i), travels.get(i));
        }
        return result;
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
