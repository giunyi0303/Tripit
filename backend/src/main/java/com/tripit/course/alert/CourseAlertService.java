package com.tripit.course.alert;

import com.tripit.ai.parse.ConditionValidator;
import com.tripit.common.config.AsyncConfig;
import com.tripit.common.error.InvalidRequestException;
import com.tripit.common.error.NotFoundException;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import com.tripit.course.CourseRecommendService;
import com.tripit.course.dto.RecommendRequest;
import com.tripit.product.ProductRegisteredEvent;
import com.tripit.region.Region;
import com.tripit.region.RegionRegistry;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

/**
 * "이 조건으로 코스가 생기면 알려줘". 조건을 저장해 두고, 매물이 새로 올라오면 거꾸로 그 매물로 코스가 완성되는
 * 조건을 찾아 알림을 보낸다. LLM은 부르지 않는다.
 */
@Slf4j
@Service
public class CourseAlertService {

    /** 회원 한 명이 동시에 기다릴 수 있는 조건 수 */
    static final int MAX_ACTIVE_PER_MEMBER = 10;
    /** 날짜를 정하지 않은 조건은 이 기간 동안 기다린다 */
    static final int OPEN_DAYS = 30;
    static final String NOTIFICATION_TYPE = "COURSE_ALERT";
    private static final Map<ProductType, String> TYPE_NAMES = Map.of(
            ProductType.STAY, "숙박권", ProductType.EXPERIENCE, "체험권", ProductType.TICKET, "이용권");

    private final CourseAlertMapper mapper;
    private final CourseRecommendService recommendService;
    private final ConditionValidator conditionValidator;
    private final RegionRegistry regions;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    /** 여기까지의 매물 번호는 이미 확인했다. 서버가 뜰 때 가장 큰 번호로 시작한다 */
    private final AtomicLong checkedUpTo = new AtomicLong(-1);

    public CourseAlertService(CourseAlertMapper mapper, CourseRecommendService recommendService,
                              ConditionValidator conditionValidator, RegionRegistry regions, ObjectMapper objectMapper,
                              Clock clock) {
        this.mapper = mapper;
        this.recommendService = recommendService;
        this.conditionValidator = conditionValidator;
        this.regions = regions;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** 같은 조건을 이미 기다리고 있으면 그 알림을 그대로 돌려준다. */
    public CourseAlert create(RecommendRequest request, long memberId) {
        CourseConditions conditions = request.toConditions();
        if (conditions.nothingChosen() && request.nights() == null) {
            throw new InvalidRequestException("조건을 하나 이상 골라 주세요.");
        }
        LocalDate today = LocalDate.now(clock);
        List<String> errors = conditionValidator.validate(conditions, today);
        if (!errors.isEmpty()) {
            throw new InvalidRequestException(String.join(", ", errors));
        }
        String json = objectMapper.writeValueAsString(request);
        CourseAlert same = mapper.findActiveSame(memberId, json, today);
        if (same != null) {
            return same;
        }
        if (mapper.countActive(memberId, today) >= MAX_ACTIVE_PER_MEMBER) {
            throw new InvalidRequestException("코스 알림은 " + MAX_ACTIVE_PER_MEMBER + "개까지 받을 수 있어요. 지난 알림을 지운 뒤 다시 시도해 주세요.");
        }
        CourseAlert alert = new CourseAlert();
        alert.setMemberId(memberId);
        alert.setConditionsJson(json);
        alert.setRegion(conditions.region());
        alert.setSummary(summary(request));
        alert.setExpiresOn(expiresOn(request, today));
        alert.setActive(true);
        alert.setCreatedAt(LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));
        mapper.insertAlert(alert);
        return alert;
    }

    public List<CourseAlert> findMine(long memberId) {
        return mapper.findByMember(memberId);
    }

    public CourseAlert findMine(long id, long memberId) {
        CourseAlert alert = mapper.findByIdAndMember(id, memberId);
        if (alert == null) {
            throw new NotFoundException("COURSE_ALERT_NOT_FOUND", "코스 알림을 찾을 수 없습니다.");
        }
        return alert;
    }

    public void delete(long id, long memberId) {
        if (mapper.deleteByIdAndMember(id, memberId) == 0) {
            throw new NotFoundException("COURSE_ALERT_NOT_FOUND", "코스 알림을 찾을 수 없습니다.");
        }
    }

    public RecommendRequest requestOf(CourseAlert alert) {
        return objectMapper.readValue(alert.getConditionsJson(), RecommendRequest.class);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startFromLatestProduct() {
        checkedUpTo.compareAndSet(-1, mapper.findMaxProductId());
    }

    /** 매물 등록이 커밋된 뒤 따로 확인한다. 실패해도 매물 등록에는 영향이 없다. */
    @Async(AsyncConfig.COURSE_ALERT_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onProductRegistered(ProductRegisteredEvent event) {
        try {
            checkNewProducts();
        } catch (RuntimeException e) {
            log.warn("코스 알림 확인 실패 sellerId={}", event.sellerId(), e);
        }
    }

    /** 아직 확인하지 않은 새 매물을 모두 기다리는 조건과 맞춰 본다. 동시에 두 번 돌지 않게 한다. */
    synchronized void checkNewProducts() {
        if (checkedUpTo.get() < 0) {
            startFromLatestProduct();
        }
        for (NewProduct product : mapper.findProductsAfter(checkedUpTo.get())) {
            checkedUpTo.set(Math.max(checkedUpTo.get(), product.id()));
            check(product);
        }
    }

    private void check(NewProduct product) {
        long started = System.nanoTime();
        LocalDate today = LocalDate.now(clock);
        List<CourseAlert> waiting = product.region() == null ? List.of()
                : mapper.findWaiting(product.region(), product.sellerId(), today);
        int matched = 0;
        for (CourseAlert alert : waiting) {
            long alertStarted = System.nanoTime();
            RecommendRequest request = requestOf(alert);
            boolean completes = recommendService.completesCourse(request.toConditions(), request.nights(),
                    product.id(), product.region(), alert.getMemberId());
            int checkMs = elapsedMs(alertStarted);
            if (completes) {
                notify(alert, product, checkMs);
                matched++;
            }
        }
        int elapsed = elapsedMs(started);
        mapper.insertRun(product.id(), waiting.size(), matched, elapsed, LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));
        log.info("course alert productId={} region={} alertsChecked={} matched={} elapsedMs={}",
                product.id(), product.region(), waiting.size(), matched, elapsed);
    }

    private void notify(CourseAlert alert, NewProduct product, int checkMs) {
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        Map<String, Object> notification = new HashMap<>();
        notification.put("memberId", alert.getMemberId());
        notification.put("type", NOTIFICATION_TYPE);
        notification.put("title", "기다리던 코스가 생겼어요");
        notification.put("body", truncate(alert.getSummary() + " · 새 매물 「" + product.title() + "」" + com.tripit.course.edit.CourseEditService.ro(product.title()) + " 코스를 만들 수 있어요", 500));
        notification.put("productId", product.id());
        notification.put("createdAt", now);
        mapper.insertNotification(notification);
        long notificationId = ((Number) notification.get("id")).longValue();
        mapper.insertHit(alert.getId(), product.id(), notificationId, checkMs, now);
    }

    public CourseAlertStats stats(int days) {
        LocalDate today = LocalDate.now(clock);
        LocalDateTime from = days <= 0 ? null : today.minusDays(days - 1L).atStartOfDay(clock.getZone())
                .withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        Map<String, Object> runs = lower(mapper.runStats(from));
        Map<String, Object> sent = lower(mapper.notificationStats(from));
        int alertsChecked = number(runs, "alerts_checked");
        int notificationsSent = number(sent, "sent");
        int opened = number(sent, "opened");
        return new CourseAlertStats(mapper.countAllActive(today), number(runs, "products_checked"), alertsChecked,
                alertsChecked == 0 ? null : (double) number(runs, "elapsed_ms") / alertsChecked,
                notificationsSent, opened, notificationsSent == 0 ? null : (double) opened / notificationsSent);
    }

    /** 화면과 알림에 쓰는 조건 요약. 예: 강릉 · 1박 2일 · 2명 · 30만 원 이하 */
    String summary(RecommendRequest r) {
        List<String> parts = new ArrayList<>();
        parts.add(r.region() == null ? "어디든" : regions.find(r.region()).map(Region::name).orElse(r.region()));
        if (r.startDate() != null || r.endDate() != null) {
            parts.add(r.startDate() == null ? r.endDate() + " 도착" : r.endDate() == null ? r.startDate() + " 출발"
                    : r.startDate().equals(r.endDate()) ? r.startDate().toString() : r.startDate() + " ~ " + r.endDate());
        } else if (r.nights() != null) {
            parts.add(r.nights() == 0 ? "당일" : r.nights() + "박 " + (r.nights() + 1) + "일");
        }
        if (r.people() != null) {
            parts.add(r.people() + "명");
        }
        if (r.budget() != null) {
            parts.add(r.budget() % 10_000 == 0 ? r.budget() / 10_000 + "만 원 이하"
                    : NumberFormat.getInstance(Locale.KOREA).format(r.budget()) + "원 이하");
        }
        if (r.productTypes() != null) {
            r.productTypes().forEach(type -> parts.add(TYPE_NAMES.getOrDefault(type, type.name())));
        }
        if (r.preferences() != null) {
            parts.addAll(r.preferences());
        }
        if (r.avoid() != null) {
            r.avoid().forEach(tag -> parts.add(tag + " 빼고"));
        }
        if (r.pace() != null) {
            parts.add(CourseConditions.RELAXED.equals(r.pace()) ? "여유롭게" : "알차게");
        }
        if (r.requiredActivities() != null) {
            r.requiredActivities().forEach(activity -> parts.add(activity + " 꼭"));
        }
        if (r.stayPolicy() != null) {
            parts.add("매일 숙소");
        }
        if (r.travelStyle() != null) {
            parts.add(switch (r.travelStyle()) {
                case CourseConditions.VALUE -> "가성비";
                case CourseConditions.REST -> "휴양";
                default -> "액티비티";
            });
        }
        return truncate(String.join(" · ", parts), 200);
    }

    /** 정한 날짜가 지나면 끝나고, 날짜가 없으면 OPEN_DAYS 동안 기다린다. */
    private static LocalDate expiresOn(RecommendRequest r, LocalDate today) {
        LocalDate last = r.endDate() != null ? r.endDate() : r.startDate();
        if (last == null) {
            return today.plusDays(OPEN_DAYS);
        }
        int flexible = r.flexibleDays() == null ? 0 : r.flexibleDays();
        return last.plusDays(flexible);
    }

    private static Map<String, Object> lower(Map<String, Object> row) {
        Map<String, Object> result = new HashMap<>();
        if (row != null) {
            row.forEach((key, value) -> result.put(key.toLowerCase(Locale.ROOT), value));
        }
        return result;
    }

    private static int number(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value instanceof Number n ? n.intValue() : 0;
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    private static int elapsedMs(long startedNanos) {
        return (int) ((System.nanoTime() - startedNanos) / 1_000_000);
    }
}
