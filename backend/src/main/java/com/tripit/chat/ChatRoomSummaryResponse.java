package com.tripit.chat;

import java.time.OffsetDateTime;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ChatRoomSummaryResponse {
    private Long roomId;                  // 클릭했을 때 열 채팅방 ID
    private Long productId;               // 연결된 상품 ID
    private String productTitle;          // 상품명
    private String productThumbnailUrl;   // 상품 대표 사진, 없으면 null
    private String productType;           // 상품 유형 (STAY, EXPERIENCE, TICKET)
    private String productStatus;         // 상품 판매 상태 (ON_SALE, RESERVED, SOLD, EXPIRED ...)
    private String myRole;                // 이 방에서 내 역할 (BUYER, SELLER)
    private Long otherMemberId;           // 내 입장에서 대화 상대의 회원 번호 (프로필을 열 때 쓴다)
    private String otherMemberNickname;   // 내 입장에서 대화 상대의 닉네임
    private String lastMessage;           // 마지막 메시지, 아직 없으면 null
    private OffsetDateTime lastMessageAt; // 마지막 메시지를 보낸 시각
    private long unreadCount;
}
