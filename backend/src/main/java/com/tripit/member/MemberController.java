package com.tripit.member;

import java.security.Principal;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;

@RestController
@RequiredArgsConstructor
public class MemberController {
    private final MemberService memberService;

    @PostMapping("/api/members")
    @ResponseStatus(HttpStatus.CREATED)
    public void createMember(@RequestBody MemberCreateRequest request) {
        memberService.createMember(request);
    }

    @GetMapping("/api/me")
    public MemberProfileResponse getMe(Principal principal) {
        return memberService.getMyProfile(principal.getName());
    }

    @PatchMapping("/api/me")
    public MemberProfileResponse updateMyNickname(
            @RequestBody MemberNicknameUpdateRequest request,
            Principal principal
    ) {
        return memberService.updateMyNickname(principal.getName(), request);
    }

    @PatchMapping("/api/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeMyPassword(
            @RequestBody MemberPasswordChangeRequest request,
            Principal principal
    ) {
        memberService.changeMyPassword(principal.getName(), request);
    }

    @PostMapping("/api/me/withdrawal")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdrawMyAccount(
            @RequestBody MemberWithdrawalRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        memberService.withdrawMyAccount(authentication.getName(), request);

        new SecurityContextLogoutHandler()
                .logout(httpRequest, httpResponse, authentication);
    }

    @ExceptionHandler(MemberService.OngoingPurchaseException.class)
    public ProblemDetail ongoingPurchase() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "진행 중인 거래가 있어요. 거래를 마친 뒤 탈퇴해 주세요.");
        problem.setProperty("code", "ONGOING_PURCHASE");
        return problem;
    }
}
