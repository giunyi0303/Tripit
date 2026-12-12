package com.tripit.member;

import java.security.Principal;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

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

}
