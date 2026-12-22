package com.tripit.member;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MemberMapper {
    // 회원가입 비밀번호 -> 해시를 통한 암호화
    int insertMember(
            @Param("loginId") String loginId,
            @Param("passwordHash") String passwordHash,
            @Param("email") String email,
            @Param("nickname") String nickname
    );

    // 로그인 조회
    MemberLoginInfo findByLoginId(@Param("loginId") String loginId);

    MemberLoginInfo findByKakaoId(@Param("kakaoId") String kakaoId);
    int insertKakaoMember(@Param("loginId") String loginId, @Param("nickname") String nickname);
    int insertKakaoAccount(@Param("kakaoId") String kakaoId, @Param("memberId") long memberId);
    int reassignWithdrawnKakaoAccount(@Param("kakaoId") String kakaoId,
            @Param("previousMemberId") long previousMemberId, @Param("newMemberId") long newMemberId);

    boolean isActiveAdmin(@Param("loginId") String loginId);

    List<Long> findActiveAdminIds();

    Long lockActiveMemberId(@Param("loginId") String loginId);

    Long lockActiveTradingMemberId(@Param("loginId") String loginId);

    Long lockActiveTradeMemberId(@Param("memberId") long memberId);

    boolean hasOngoingPurchase(@Param("memberId") long memberId);
    // 마이페이지에 표시할 조회 기능
    MemberProfileResponse findProfileByLoginId(@Param("loginId") String loginId);
    // 가입된 회원 닉네임 변경
    int markNicknameConfigured(@Param("loginId") String loginId);

    int updateNickname(
            @Param("loginId") String loginId,
            @Param("nickname") String nickname
    );

    // 해시값 끼리 변경해서 비밀번호 변경
    int updatePasswordHash(
            @Param("memberId") long memberId,
            @Param("expectedPasswordHash") String expectedPasswordHash,
            @Param("newPasswordHash") String newPasswordHash
    );

    // 본인 확인에 사용한 해시가 그대로인 활성 계정을 탈퇴 처리한다.
    int withdrawKakaoMember(@Param("memberId") long memberId);

    int withdrawActiveMember(
            @Param("memberId") long memberId,
            @Param("expectedPasswordHash") String expectedPasswordHash
    );
}
