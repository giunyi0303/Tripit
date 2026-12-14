package com.tripit.course.cache;

import com.tripit.course.product.ProductStatusChangedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 상품 상태가 바뀌면 그 상품이 든 추천 캐시를 지운다 (노션 9장).
 *
 * <p>AFTER_COMMIT: 거래 트랜잭션이 확정된 뒤에만 지운다. 롤백되면 지우지 않는다.
 * 트랜잭션 밖에서 발행된 이벤트(fallbackExecution)는 되돌릴 일이 없으므로 바로 처리한다.
 */
@Slf4j
@Component
public class RecommendCacheInvalidator {

    private final RecommendResultStore store;

    public RecommendCacheInvalidator(RecommendResultStore store) {
        this.store = store;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(ProductStatusChangedEvent event) {
        int removed = store.invalidateProduct(event.productId());
        log.info("상품 상태 변경 productId={} status={} → 추천 캐시 {}건 삭제",
                event.productId(), event.status(), removed);
    }
}
