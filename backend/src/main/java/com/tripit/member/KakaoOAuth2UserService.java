package com.tripit.member;

import java.util.Map;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class KakaoOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {
    private final KakaoMemberService members;
    private final MemberMapper mapper;
    private final KakaoWithdrawalVerification withdrawal;
    private final DefaultOAuth2UserService delegate = new DefaultOAuth2UserService();

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) {
        if (!"kakao".equals(request.getClientRegistration().getRegistrationId())) {
            throw new OAuth2AuthenticationException(new OAuth2Error("unsupported_provider"));
        }
        OAuth2User profile = delegate.loadUser(request);
        String expected = withdrawal.expectedLogin();
        if (expected == null) return toMemberPrincipal(profile);
        Object externalId = profile.getAttribute("id");
        MemberLoginInfo existing = externalId == null ? null : mapper.findByKakaoId(externalId.toString());
        if (existing == null || !expected.equals(existing.getLoginId()) || !"ACTIVE".equals(existing.getStatus())) {
            throw new OAuth2AuthenticationException(new OAuth2Error("withdrawal_account_mismatch"));
        }
        withdrawal.verified(expected, externalId.toString(), request.getAccessToken().getTokenValue(), request.getAccessToken().getExpiresAt());
        return new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("ROLE_USER")), Map.of("loginId", expected), "loginId");
    }

    OAuth2User toMemberPrincipal(OAuth2User kakao) {
        Object id = kakao.getAttribute("id");
        if (id == null || !id.toString().matches("[1-9][0-9]{0,19}")) {
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_kakao_id"));
        }
        String nickname = null;
        Object account = kakao.getAttribute("kakao_account");
        if (account instanceof Map<?, ?> data && data.get("profile") instanceof Map<?, ?> profile
                && profile.get("nickname") instanceof String name) nickname = name;
        String loginId = members.resolveLoginId(id.toString(), nickname);
        // All existing APIs use Principal.getName() as members.login_id.
        // Do not use the external numeric ID or retain provider profile data in the session.
        return new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("ROLE_USER")),
                Map.of("loginId", loginId), "loginId");
    }
}
