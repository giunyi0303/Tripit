package com.tripit.member;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MemberUserDetailsService implements UserDetailsService {

    private final MemberMapper memberMapper;

    @Override
    public UserDetails loadUserByUsername(String loginId) {
        MemberLoginInfo member = memberMapper.findByLoginId(loginId);

        if (member == null || member.getPasswordHash() == null) {
            throw new UsernameNotFoundException("회원을 찾을 수 없습니다.");
        }

        return User.withUsername(member.getLoginId())
                .password(member.getPasswordHash())
                .roles("USER")
                .disabled(!"ACTIVE".equals(member.getStatus()))
                .build();
    }
}
