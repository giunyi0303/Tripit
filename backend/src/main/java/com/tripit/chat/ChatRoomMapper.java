package com.tripit.chat;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ChatRoomMapper {

    PurchaseParticipants findPurchaseParticipants(@Param("requestId") long requestId, @Param("memberId") long memberId);

    record PurchaseParticipants(long productId, long buyerId, long sellerId) {}

    Long lockParticipantRoom(@Param("roomId") long roomId, @Param("memberId") long memberId);

    Long lockLatestMessageId(@Param("roomId") long roomId);

    void saveReadCutoff(@Param("roomId") long roomId, @Param("memberId") long memberId,
                        @Param("throughMessageId") long throughMessageId);

    void markDeparted(@Param("roomId") long roomId, @Param("memberId") long memberId);

    void clearDeparture(@Param("roomId") long roomId, @Param("memberId") long memberId);

    // 채팅방이 있는지 확인
    Long findRoomIdByProductAndBuyer(
            @Param("productId") long productId,
            @Param("buyerId") long buyerId
    );

    // 채팅방을 새로 생성 하던가 있으면 유지
    void insertRoomIfAbsent(
            @Param("productId") long productId,
            @Param("buyerId") long buyerId,
            @Param("sellerId") long sellerId
    );

    // 만든 패팅방 이이디와 연결 상태를 가져옴
    Long findRoomIdAfterInsert(
            @Param("productId") long productId,
            @Param("buyerId") long buyerId
    );
    // 파냄 중인 상품의 판매자 ID를 먼저 조화
    Long findAvailableSellerIdByProductId(@Param("productId") long productId);

    // 로그인 한 회원이 채팅으로 들어갈떄 내역을 볼수 있게
    List<ChatRoomSummaryResponse> findRoomsByMemberId(
            @Param("memberId") long memberId
    );
}