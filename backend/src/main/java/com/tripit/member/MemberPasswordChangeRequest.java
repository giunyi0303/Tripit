package com.tripit.member;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MemberPasswordChangeRequest {

    private String currentPassword; // 본인 확인에 사용할 현재 비밀번호
    private String newPassword;     // 변경할 새 비밀번호
}