package com.tripit.member;

import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class KakaoMemberService {
    private final MemberMapper members;
    private final TransactionTemplate transactions;

    public KakaoMemberService(MemberMapper members, PlatformTransactionManager transactionManager) {
        this.members = members;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public String resolveLoginId(String kakaoId, String nickname) {
        MemberLoginInfo member;
        try {
            member = transactions.execute(status -> {
                MemberLoginInfo existing = members.findByKakaoId(kakaoId);
                if (existing != null && (!"WITHDRAWN".equals(existing.getStatus()) || existing.isTradingRestricted())) {
                    return existing;
                }
                String loginId = "kakao_" + UUID.randomUUID().toString().replace("-", "");
                members.insertKakaoMember(loginId, normalizeNickname(nickname));
                MemberLoginInfo created = members.findByLoginId(loginId);
                if (existing == null) {
                    members.insertKakaoAccount(kakaoId, created.getId());
                } else if (members.reassignWithdrawnKakaoAccount(kakaoId, existing.getId(), created.getId()) != 1) {
                    // Another signup or moderation change won. Roll back this new member,
                    // then load the winning mapping outside this transaction.
                    throw new DuplicateKeyException("Kakao account changed during signup");
                }
                return created;
            });
        } catch (DuplicateKeyException exception) {
            // A concurrent first login or rejoin may have linked the same Kakao account.
            // The losing transaction rolls back its new member before this fresh lookup.
            member = members.findByKakaoId(kakaoId);
            if (member == null) throw exception;
        }
        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new OAuth2AuthenticationException(new OAuth2Error("inactive_member"));
        }
        return member.getLoginId();
    }

    private String normalizeNickname(String nickname) {
        String value = nickname == null ? "" : nickname.strip();
        if (value.isEmpty()) return "카카오 회원";
        // Keep within VARCHAR(50), including supplementary Unicode characters.
        int end = Math.min(value.length(), 50);
        if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))) end--;
        return value.substring(0, end);
    }
}
