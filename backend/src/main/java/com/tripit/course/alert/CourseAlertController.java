package com.tripit.course.alert;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.tripit.course.dto.RecommendRequest;
import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 코스 알림. 모두 로그인이 필요하고 본인 알림만 다룬다. */
@RestController
@RequestMapping("/api/course-alerts")
public class CourseAlertController {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final CourseAlertService service;
    private final MemberMapper memberMapper;

    public CourseAlertController(CourseAlertService service, MemberMapper memberMapper) {
        this.service = service;
        this.memberMapper = memberMapper;
    }

    /**
     * @param conditions 추천 요청과 같은 모양
     * @param active 날짜가 지나지 않아 아직 기다리는 중인지
     * @param hitCount 지금까지 보낸 알림 수
     */
    public record AlertView(long id, String summary, RecommendRequest conditions,
                            @JsonFormat(pattern = "yyyy-MM-dd") LocalDate expiresOn, boolean active,
                            @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime createdAt, int hitCount,
                            @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime lastHitAt) {
    }

    public record CreatedAlert(long id, String summary) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedAlert create(@Valid @RequestBody RecommendRequest request, Principal principal) {
        CourseAlert alert = service.create(request, memberId(principal));
        return new CreatedAlert(alert.getId(), alert.getSummary());
    }

    @GetMapping
    public List<AlertView> mine(Principal principal) {
        return service.findMine(memberId(principal)).stream().map(this::view).toList();
    }

    @GetMapping("/{id}")
    public AlertView one(@PathVariable("id") long id, Principal principal) {
        return view(service.findMine(id, memberId(principal)));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable("id") long id, Principal principal) {
        service.delete(id, memberId(principal));
    }

    private AlertView view(CourseAlert a) {
        LocalDate today = LocalDate.now(SEOUL);
        return new AlertView(a.getId(), a.getSummary(), service.requestOf(a), a.getExpiresOn(),
                a.isActive() && !a.getExpiresOn().isBefore(today), local(a.getCreatedAt()), a.getHitCount(),
                local(a.getLastHitAt()));
    }

    private static LocalDateTime local(LocalDateTime utc) {
        return utc == null ? null : utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(SEOUL).toLocalDateTime();
    }

    private long memberId(Principal principal) {
        MemberLoginInfo member = memberMapper.findByLoginId(principal.getName());
        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "활성 회원 정보를 찾을 수 없습니다.");
        }
        return member.getId();
    }
}
