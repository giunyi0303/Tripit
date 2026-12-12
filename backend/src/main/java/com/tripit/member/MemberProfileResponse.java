package com.tripit.member;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MemberProfileResponse {

    private String loginId;  // 로그인과 화면 표시에 사용하는 아이디
    private String nickname; // 마이페이지에 표시할 닉네임
}