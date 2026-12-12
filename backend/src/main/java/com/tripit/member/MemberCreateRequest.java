package com.tripit.member;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MemberCreateRequest {

    private String loginId;  // 로그인에 사용할 아이디
    private String password; // 회원가입 폼에서 입력한 비밀번호
    private String email;    // 회원 이메일
    private String nickname; // 화면에 표시할 닉네임
}