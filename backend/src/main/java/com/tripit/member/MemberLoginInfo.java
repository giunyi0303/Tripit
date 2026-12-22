package com.tripit.member;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MemberLoginInfo {

    private boolean tradingRestricted;
    private long id;             // 회원 번호
    private String loginId;       // 로그인 아이디
    private String passwordHash;  // DB에 저장된 비밀번호 해시
    private String status;        // 계정 상태 (예: ACTIVE)
}