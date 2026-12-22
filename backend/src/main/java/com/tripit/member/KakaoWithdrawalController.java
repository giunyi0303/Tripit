package com.tripit.member;

import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class KakaoWithdrawalController {
    private final MemberService members;
    private final KakaoWithdrawalVerification verification;

    @PostMapping("/api/me/withdrawal/kakao/reauth")
    public Map<String, String> begin(Principal principal, HttpServletRequest request) {
        MemberProfileResponse profile = members.getMyProfile(principal.getName());
        if (!"KAKAO".equals(profile.getLoginProvider()) || profile.isPasswordChangeAllowed()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "카카오 가입 계정만 사용할 수 있어요.");
        }
        verification.begin(request.getSession(), principal.getName());
        return Map.of("authorizationUrl", "/oauth2/authorization/kakao");
    }

    @GetMapping("/api/me/withdrawal/kakao/verification")
    public Map<String, Boolean> status(Principal principal, HttpServletRequest request) {
        return Map.of("verified", verification.proof(request.getSession(false), principal.getName()) != null);
    }

    @PostMapping("/api/me/withdrawal/kakao/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(HttpServletRequest request) { verification.clear(request.getSession(false)); }

    @PostMapping("/api/me/withdrawal/kakao")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@RequestBody MemberWithdrawalRequest body, Authentication auth,
                         HttpServletRequest request, HttpServletResponse response) {
        var proof = verification.proof(request.getSession(false), auth.getName());
        try {
            members.withdrawKakaoAccount(auth.getName(), proof, body.isConfirmListingClosure());
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode().value() == 502) verification.clear(request.getSession(false));
            throw exception;
        }
        verification.clear(request.getSession(false));
        new SecurityContextLogoutHandler().logout(request, response, auth);
    }

    @ExceptionHandler(MemberService.OngoingPurchaseException.class)
    public ProblemDetail ongoingPurchase() {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "진행 중인 거래가 있어요. 거래를 마친 뒤 탈퇴해 주세요.");
        problem.setProperty("code", "ONGOING_PURCHASE");
        return problem;
    }
}
