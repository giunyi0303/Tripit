package com.tripit.course.product;

/**
 * 매물 내용이나 상태가 바뀌어 products.version이 오를 때 ProductService·MemberService가 발행하는 이벤트.
 *
 * <p>매물을 바꾸는 트랜잭션 안에서 발행하고, 받는 쪽(RecommendCacheInvalidator)은 커밋된 뒤에만 처리한다.
 *
 * @param status 바뀐 뒤 상태 (ON_SALE, STOPPED 등)
 */
public record ProductStatusChangedEvent(long productId, String status) {
}
