package com.tripit.member;

import java.nio.charset.StandardCharsets;

import com.tripit.product.ProductMapper;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class MemberService {

    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_LENGTH = 18;
    private static final int BCRYPT_MAX_BYTES = 72;

    private final MemberMapper memberMapper;
    private final ProductMapper productMapper;
    private final PasswordEncoder passwordEncoder;
    private final KakaoUnlinkClient kakaoUnlink;

    public void createMember(MemberCreateRequest request) {
        if (request.getEmail() == null || request.getEmail().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이메일을 입력해 주세요.");
        }
        validateNewPassword(request.getPassword());
        String passwordHash = passwordEncoder.encode(request.getPassword());

        memberMapper.insertMember(
                request.getLoginId(),
                passwordHash,
                request.getEmail(),
                request.getNickname()
        );
    }

    public MemberProfileResponse getMyProfile(String loginId) {
        MemberProfileResponse profile = memberMapper.findProfileByLoginId(loginId);

        if (profile == null) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "활성 회원 정보를 찾을 수 없습니다."
            );
        }

        return profile;
    }

    @Transactional
    public MemberProfileResponse updateMyNickname(
            String loginId,
            MemberNicknameUpdateRequest request
    ) {
        String nickname = request.getNickname();

        if (nickname == null || nickname.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "닉네임을 입력해 주세요."
            );
        }

        String trimmedNickname = nickname.strip();
        if (trimmedNickname.length() > 50) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "닉네임은 50자 이내로 입력해 주세요."
            );
        }

        memberMapper.updateNickname(loginId, trimmedNickname);
        memberMapper.markNicknameConfigured(loginId);
        return getMyProfile(loginId);
    }

    @Transactional
    public void changeMyPassword(
            String loginId,
            MemberPasswordChangeRequest request
    ) {
        String currentPassword = request.getCurrentPassword();
        String newPassword = request.getNewPassword();

        if (currentPassword == null || currentPassword.isEmpty()
                || currentPassword.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "현재 비밀번호를 확인해 주세요."
            );
        }

        validateNewPassword(newPassword);

        MemberLoginInfo member = memberMapper.findByLoginId(loginId);
        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "활성 회원 정보를 찾을 수 없습니다."
            );
        }

        String existingHash = member.getPasswordHash();
        if (existingHash == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "카카오 가입 계정은 비밀번호를 변경할 수 없어요.");
        }
        if (!passwordEncoder.matches(currentPassword, existingHash)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "현재 비밀번호가 올바르지 않습니다."
            );
        }

        if (passwordEncoder.matches(newPassword, existingHash)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "현재 비밀번호와 다른 비밀번호를 입력해 주세요."
            );
        }

        String newHash = passwordEncoder.encode(newPassword);
        int updated = memberMapper.updatePasswordHash(
                member.getId(), existingHash, newHash
        );

        if (updated == 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "계정 정보가 변경됐어요. 다시 시도해 주세요."
            );
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void withdrawMyAccount(String loginId, MemberWithdrawalRequest request) {
        String currentPassword = request.getCurrentPassword();
        if (currentPassword == null || currentPassword.isEmpty()
                || currentPassword.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "현재 비밀번호를 확인해 주세요."
            );
        }

        MemberLoginInfo member = memberMapper.findByLoginId(loginId);
        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "활성 회원 정보를 찾을 수 없습니다."
            );
        }

        String existingHash = member.getPasswordHash();
        if (existingHash == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "카카오 가입 계정은 카카오 본인 확인 후 탈퇴해야 해요.");
        }
        if (!passwordEncoder.matches(currentPassword, existingHash)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "현재 비밀번호가 올바르지 않습니다."
            );
        }

        long memberId = member.getId();
        if (memberMapper.withdrawActiveMember(memberId, existingHash) == 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "계정 정보가 바뀌었어요. 다시 시도해 주세요."
            );
        }

        // The account update holds the same member row lock as purchase acceptance.
        if (memberMapper.hasOngoingPurchase(memberId)) {
            throw new OngoingPurchaseException();
        }

        if (productMapper.countActiveBySellerId(memberId) > 0 && !request.isConfirmListingClosure()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "판매 중인 매물의 판매 중지에 동의해 주세요."
            );
        }

        productMapper.stopActiveBySellerId(memberId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void withdrawKakaoAccount(String loginId, KakaoWithdrawalVerification.Proof proof, boolean confirmListingClosure) {
        if (proof == null || !loginId.equals(proof.loginId()) || !proof.expires().isAfter(java.time.Instant.now())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "카카오 본인 확인을 다시 진행해 주세요.");
        }
        Long id = memberMapper.lockActiveMemberId(loginId);
        MemberLoginInfo linked = memberMapper.findByKakaoId(proof.kakaoId());
        if (id == null || linked == null || id.longValue() != linked.getId() || linked.getPasswordHash() != null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "탈퇴할 계정을 확인해 주세요.");
        }
        if (memberMapper.hasOngoingPurchase(id)) throw new OngoingPurchaseException();
        if (productMapper.countActiveBySellerId(id) > 0 && !confirmListingClosure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "판매 중인 매물의 판매 중지에 동의해 주세요.");
        }
        if (memberMapper.withdrawKakaoMember(id) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "계정 정보가 바뀌었어요. 다시 시도해 주세요.");
        }
        productMapper.stopActiveBySellerId(id);
        // Last step before DB commit. Provider failures roll back local account/listing changes.
        kakaoUnlink.unlink(proof.token(), proof.kakaoId());
    }

    static final class OngoingPurchaseException extends RuntimeException {}

    private void validateNewPassword(String password) {
        if (password == null || password.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "새 비밀번호를 입력해 주세요."
            );
        }

        int length = password.codePointCount(0, password.length());
        if (length < MIN_PASSWORD_LENGTH || length > MAX_PASSWORD_LENGTH) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "새 비밀번호는 %d자 이상 %d자 이하로 입력해 주세요."
                            .formatted(MIN_PASSWORD_LENGTH, MAX_PASSWORD_LENGTH)
            );
        }
    }
}
