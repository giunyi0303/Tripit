package com.tripit.member;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MemberProfileResponse {

    private boolean nicknameSetupRequired;
    private String loginProvider;
    private boolean passwordChangeAllowed;
    private Long memberId;   // 회원 ID. 상품 상세에서 내 상품인지 알 때 쓴다
    private String loginId;  // 로그인과 화면 표시에 사용하는 아이디
    private String nickname; // 마이페이지에 표시할 닉네임
}