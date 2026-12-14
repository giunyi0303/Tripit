package com.tripit.course;

import com.tripit.ai.parse.ConditionParseService;
import com.tripit.ai.parse.ParseResult;
import com.tripit.ai.reason.ReasonService;
import com.tripit.ai.reason.ReasonsRequest;
import com.tripit.ai.reason.ReasonsResponse;
import com.tripit.course.dto.ParseRequest;
import com.tripit.course.dto.RecommendRequest;
import com.tripit.course.dto.RecommendResponse;
import com.tripit.member.MemberService;
import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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
    private final MemberService memberService;

    public CourseController(ConditionParseService parseService, CourseRecommendService recommendService,
                            ReasonService reasonService, MemberService memberService) {
        this.parseService = parseService;
        this.recommendService = recommendService;
        this.reasonService = reasonService;
        this.memberService = memberService;
    }

    /** 자연어 → 조건 JSON. 빠진 값은 missingFields로 돌려 프론트가 재질문한다. */
    @PostMapping("/parse")
    public ParseResult parse(@Valid @RequestBody ParseRequest request, Principal principal) {
        return parseService.parse(request.sentence(), memberService.requireActiveMemberId(principal.getName()));
    }

    /** 조건 → 코스 최대 3개. */
    @PostMapping("/recommend")
    public RecommendResponse recommend(@Valid @RequestBody RecommendRequest request) {
        return recommendService.recommend(request.toConditions());
    }

    /** recommend 결과(requestId)의 코스별 추천 이유. 결과가 없거나 만료되면 404. */
    @PostMapping("/reasons")
    public ReasonsResponse reasons(@Valid @RequestBody ReasonsRequest request, Principal principal) {
        return reasonService.reasons(request.requestId(), memberService.requireActiveMemberId(principal.getName()));
    }
}
