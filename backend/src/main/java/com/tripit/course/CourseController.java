package com.tripit.course;

import com.tripit.ai.parse.ConditionParseService;
import com.tripit.ai.parse.ParseResult;
import com.tripit.ai.reason.ReasonService;
import com.tripit.ai.reason.ReasonsRequest;
import com.tripit.ai.reason.ReasonsResponse;
import com.tripit.course.dto.AnchorRequest;
import com.tripit.course.dto.AnchorResponse;
import com.tripit.course.dto.ParseRequest;
import com.tripit.course.product.Product;
import com.tripit.course.dto.RecommendRequest;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.RecommendResponse;
import com.tripit.course.dto.ReplaceItemRequest;
import com.tripit.course.dto.ReplaceItemResponse;
import com.tripit.course.saved.ApplyRepairRequest;
import com.tripit.course.saved.RepairResponse;
import com.tripit.course.saved.SaveCourseRequest;
import com.tripit.course.saved.SavedCourseDetail;
import com.tripit.course.saved.SavedCourseIdResponse;
import com.tripit.course.saved.SavedCourseService;
import com.tripit.course.saved.SavedCourseSummary;
import com.tripit.course.edit.CourseEditRequest;
import com.tripit.course.edit.CourseEditResponse;
import com.tripit.course.edit.CourseEditService;
import com.tripit.course.tradeoff.TradeOffAdvisor;
import com.tripit.course.tradeoff.TradeOffResponse;
import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import jakarta.validation.Valid;
import java.security.Principal;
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

/**
 * parse와 recommend를 분리한 이유: LLM이 느리거나 실패해도 폼 조건은 바로 추천까지 갈 수 있게 (노션 6장).
 * 추천 이유는 LLM 지연이 3초 목표를 깨지 않도록 코스 응답 뒤 프론트가 따로 요청한다 (노션 11장).
 * 다른 개인 기능과 같이 로그인이 필요하다 (ai_call_logs.member_id가 필수).
 */
@RestController
@RequestMapping("/api/courses")
public class CourseController {

    private final ConditionParseService parseService;
    private final CourseRecommendService recommendService;
    private final ReasonService reasonService;
    private final SavedCourseService savedCourseService;
    private final MemberMapper memberMapper;
    private final TradeOffAdvisor tradeOffAdvisor;
    private final CourseEditService courseEditService;

    public CourseController(ConditionParseService parseService, CourseRecommendService recommendService,
                            ReasonService reasonService, SavedCourseService savedCourseService,
                            MemberMapper memberMapper, TradeOffAdvisor tradeOffAdvisor, CourseEditService courseEditService) {
        this.tradeOffAdvisor = tradeOffAdvisor;
        this.courseEditService = courseEditService;
        this.parseService = parseService;
        this.recommendService = recommendService;
        this.reasonService = reasonService;
        this.savedCourseService = savedCourseService;
        this.memberMapper = memberMapper;
    }

    /** 자연어 → 조건 JSON. previousConditions가 있으면 이번 문장에서 말한 조건만 고친다. 빠진 값은 missingFields로 알려 준다. */
    @PostMapping("/parse")
    public ParseResult parse(@Valid @RequestBody ParseRequest request, Principal principal) {
        return parseService.parse(request.sentence(), request.previousConditions(), memberIdOrNull(principal));
    }

    /** 조건 → 코스 최대 3개. 조건은 모두 선택이고, 하나도 없으면 무작위로 추천한다. */
    @PostMapping("/recommend")
    public RecommendResponse recommend(@Valid @RequestBody RecommendRequest request, Principal principal) {
        return recommendService.recommend(request.toConditions(), request.nights(), memberIdOrNull(principal),
                request.anchorProductId());
    }

    /** 매물 하나를 중심으로 코스를 만들기 전에 그 매물을 쓸 수 있는지 확인하고 기본 지역과 날짜를 알려 준다. */
    @PostMapping("/anchor")
    public AnchorResponse anchor(@Valid @RequestBody AnchorRequest request, Principal principal) {
        Product p = recommendService.anchorProduct(request.productId(), memberIdOrNull(principal));
        return new AnchorResponse(p.getId(), p.getTitle(), p.getType(), p.getRegionCode(), p.getTransferPrice(),
                p.getOriginPrice(), p.getPeople(), p.getStartAt(), p.getEndAt(), AnchorTrip.firstDay(p), AnchorTrip.lastDay(p));
    }

    /** 코스가 3개보다 적게 나오는 조건이면 하나씩 바꿔 보고 코스가 더 나오는 대안을 알려 준다. LLM은 부르지 않는다. */
    @PostMapping("/tradeoffs")
    public TradeOffResponse tradeOffs(@Valid @RequestBody RecommendRequest request, Principal principal) {
        return tradeOffAdvisor.suggest(request, memberIdOrNull(principal));
    }

    /** "2번 코스에서 숙소만 더 싼 걸로"처럼 말로 코스를 고친다. 규칙으로 읽고 LLM은 부르지 않는다. */
    @PostMapping("/edit")
    public CourseEditResponse edit(@Valid @RequestBody CourseEditRequest request, Principal principal) {
        return courseEditService.edit(request, memberIdOrNull(principal));
    }

    /** 추천 코스에서 매물 하나만 다른 것으로 바꾼다. LLM은 부르지 않는다. */
    @PostMapping("/replace")
    public ReplaceItemResponse replace(@Valid @RequestBody ReplaceItemRequest request, Principal principal) {
        CourseDto course = recommendService.replaceItem(request.requestId(), request.rank(), request.productId(),
                request.excluded(), memberIdOrNull(principal));
        return new ReplaceItemResponse(course, reasonService.replaceReason(request.requestId(), course));
    }

    /** recommend 결과(requestId)의 코스별 추천 이유. 결과가 없거나 만료되면 404. */
    @PostMapping("/reasons")
    public ReasonsResponse reasons(@Valid @RequestBody ReasonsRequest request, Principal principal) {
        return reasonService.reasons(request.requestId(), memberIdOrNull(principal));
    }

    /** 추천받은 코스를 저장한다. 추천 결과가 만료됐으면 404. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SavedCourseIdResponse save(@Valid @RequestBody SaveCourseRequest request, Principal principal) {
        return new SavedCourseIdResponse(savedCourseService.save(request, activeMemberId(principal)));
    }

    @GetMapping("/me")
    public List<SavedCourseSummary> myCourses(Principal principal) {
        return savedCourseService.findMine(activeMemberId(principal));
    }

    /** 본인이 저장한 코스만 조회하고 삭제할 수 있다. 아니면 404. */
    @GetMapping("/{id}")
    public SavedCourseDetail myCourse(@PathVariable("id") long id, Principal principal) {
        return savedCourseService.findDetail(id, activeMemberId(principal));
    }

    /** 저장 코스에서 판매가 끝난 매물을 다른 매물로 채운 대체 코스를 찾는다. LLM은 부르지 않는다. */
    @PostMapping("/{id}/repair")
    public RepairResponse repair(@PathVariable("id") long id, Principal principal) {
        return savedCourseService.repair(id, activeMemberId(principal));
    }

    /** 찾은 대체 코스 하나를 저장 코스에 적용한다. */
    @PostMapping("/{id}/repair/apply")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void applyRepair(@PathVariable("id") long id, @Valid @RequestBody ApplyRepairRequest request, Principal principal) {
        savedCourseService.applyRepair(id, activeMemberId(principal), request.requestId(), request.rank());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMyCourse(@PathVariable("id") long id, Principal principal) {
        savedCourseService.delete(id, activeMemberId(principal));
    }

    /** 추천 기능은 로그인하지 않아도 쓸 수 있다. 비회원이면 null이다. */
    private Long memberIdOrNull(Principal principal) {
        return principal == null ? null : activeMemberId(principal);
    }

    private long activeMemberId(Principal principal) {
        MemberLoginInfo member = memberMapper.findByLoginId(principal.getName());
        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "활성 회원 정보를 찾을 수 없습니다.");
        }
        return member.getId();
    }
}
