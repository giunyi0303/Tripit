package com.tripit.evidence;

import java.time.ZoneId;
import java.time.ZoneOffset;

import com.tripit.evidence.ProductEvidenceMapper.ProductForEvidence;
import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class ProductEvidenceService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final MemberMapper memberMapper;
    private final ProductEvidenceMapper evidenceMapper;

    @Transactional
    public void submit(long productId, String loginId, ProductEvidenceRequest request) {
        MemberLoginInfo seller = memberMapper.findByLoginId(loginId);
        if (seller == null || !"ACTIVE".equals(seller.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "증빙을 제출할 수 있는 계정인지 확인해 주세요.");
        }

        ProductForEvidence product = evidenceMapper.lockProduct(productId);
        if (product == null || product.getSellerId() == null || product.getSellerId() != seller.getId()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "본인이 등록한 상품을 찾을 수 없습니다.");
        }

        var usageDate = product.getUsageStartAt().atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(SEOUL).toLocalDate();
        if (!usageDate.equals(request.getUsageDate()) || product.getCapacity() != request.getPeople()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이용 날짜와 인원이 상품 정보와 일치해야 합니다.");
        }

        String currentStatus = evidenceMapper.findReviewStatus(productId);
        if ("APPROVED".equals(currentStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 승인된 증빙입니다.");
        }

        if (currentStatus == null) {
            evidenceMapper.insertSubmission(productId, request);
        } else {
            evidenceMapper.replaceSubmission(productId, request);
        }
    }
}
