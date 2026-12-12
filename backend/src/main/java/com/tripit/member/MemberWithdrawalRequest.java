package com.tripit.member;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MemberWithdrawalRequest {

    private String currentPassword;          // 탈퇴전 본인 확인 비밀번호
    private boolean confirmListingClosure;   // 판매중인 매물이 있는데 탈퇴할껀지
}