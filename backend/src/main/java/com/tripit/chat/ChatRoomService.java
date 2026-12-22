package com.tripit.chat;

import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ChatRoomService {

    private final MemberMapper memberMapper;
    private final ChatRoomMapper chatRoomMapper;

    @Transactional
    public ChatRoomResponse openRoom(long productId, String loginId) {
        MemberLoginInfo buyer = memberMapper.findByLoginId(loginId);
        if (buyer == null || !"ACTIVE".equals(buyer.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "채팅을 시작할 수 있는 회원 계정인지 확인해 주세요."
            );
        }

        if (buyer.isTradingRestricted()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "거래 이용 제한 상태에서는 새 채팅을 시작할 수 없어요.");
        }
        Long sellerId = chatRoomMapper.findAvailableSellerIdByProductId(productId);
        if (sellerId == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "채팅할 수 있는 판매 상품을 찾을 수 없습니다."
            );
        }

        long buyerId = buyer.getId();
        if (buyerId == sellerId.longValue()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "본인이 등록한 상품에서는 채팅을 시작할 수 없습니다."
            );
        }

        if (memberMapper.lockActiveTradeMemberId(Math.min(buyerId, sellerId)) == null
                || memberMapper.lockActiveTradeMemberId(Math.max(buyerId, sellerId)) == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "거래 이용 제한 계정은 새 채팅을 시작할 수 없어요.");
        }
        Long existingRoomId = chatRoomMapper.findRoomIdByProductAndBuyer(productId, buyerId);
        if (existingRoomId != null) {
            chatRoomMapper.lockParticipantRoom(existingRoomId, buyerId);
            chatRoomMapper.clearDeparture(existingRoomId, buyerId);
            return new ChatRoomResponse(existingRoomId);
        }

        chatRoomMapper.insertRoomIfAbsent(productId, buyerId, sellerId);

        Long roomId = chatRoomMapper.findRoomIdAfterInsert(productId, buyerId);
        if (roomId == null) {
            throw new IllegalStateException("생성한 채팅방을 조회할 수 없습니다.");
        }

        return new ChatRoomResponse(roomId);
    }

    @Transactional
    public ChatRoomResponse openPurchaseRoom(long requestId, String loginId) {
        long memberId = requireActiveMember(loginId);
        var purchase = chatRoomMapper.findPurchaseParticipants(requestId, memberId);
        if (purchase == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        chatRoomMapper.insertRoomIfAbsent(purchase.productId(), purchase.buyerId(), purchase.sellerId());
        Long roomId = chatRoomMapper.findRoomIdAfterInsert(purchase.productId(), purchase.buyerId());
        if (roomId == null) throw new IllegalStateException("Could not open purchase chat");
        chatRoomMapper.lockParticipantRoom(roomId, memberId);
        chatRoomMapper.clearDeparture(roomId, memberId);
        return new ChatRoomResponse(roomId, purchase.productId());
    }

    @Transactional
    public void leaveRoom(long roomId, String loginId) {
        long memberId = requireActiveMember(loginId);
        if (chatRoomMapper.lockParticipantRoom(roomId, memberId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅방을 찾을 수 없어요.");
        }
        Long latestMessageId = chatRoomMapper.lockLatestMessageId(roomId);
        chatRoomMapper.saveReadCutoff(roomId, memberId, latestMessageId == null ? 0L : latestMessageId);
        chatRoomMapper.markDeparted(roomId, memberId);
    }

    @Transactional(readOnly = true)
    public List<ChatRoomSummaryResponse> getMyRooms(String loginId) {
        return chatRoomMapper.findRoomsByMemberId(requireActiveMember(loginId));
    }

    private long requireActiveMember(String loginId) {
        MemberLoginInfo member = memberMapper.findByLoginId(loginId);

        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "채팅을 사용할 수 있는 계정인지 확인해 주세요."
            );
        }

        return member.getId();
    }

}