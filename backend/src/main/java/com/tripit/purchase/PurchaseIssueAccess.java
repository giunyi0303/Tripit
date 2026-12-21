package com.tripit.purchase;

import com.tripit.member.MemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PurchaseIssueAccess {

    private final MemberMapper members;

    public boolean canManage(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)
                && members.isActiveAdmin(authentication.getName());
    }
}
