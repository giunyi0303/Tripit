package com.tripit.course.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.condition.ProductType;
import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.CourseItemDto;
import com.tripit.course.product.ProductStatusChangedEvent;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 노션 9장 정합성 시퀀스: 상품 상태가 바뀌면 거래 트랜잭션이 커밋된 뒤에만 그 상품이 든 추천 캐시를 지운다.
 */
@SpringBootTest
@ActiveProfiles("test")
class RecommendCacheInvalidatorTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);

    @Autowired
    RecommendResultStore store;
    @Autowired
    ApplicationEventPublisher publisher;
    @Autowired
    TransactionTemplate transactions;

    @BeforeEach
    void setUp() {
        store.clearConditionCache();
        store.putByConditions("cond-a", cached(101L, 102L), store.token());
        store.putByConditions("cond-b", cached(103L), store.token());
    }

    private static CachedRecommendation cached(Long... productIds) {
        List<CourseItemDto> items = java.util.Arrays.stream(productIds)
                .map(id -> new CourseItemDto(id, 1, ProductType.EXPERIENCE, "상품" + id, DAY1.atTime(10, 0),
                        DAY1.atTime(12, 0), 10_000, 20_000, 1, 1, null))
                .toList();
        CourseDto course = new CourseDto(1, DAY1, DAY1, "GANGNEUNG", items, List.of(), 10_000, 20_000, 0.5, true);
        return new CachedRecommendation(List.of(course), null, null);
    }

    @Test
    void 커밋되면_그_상품이_든_캐시만_지운다() {
        transactions.executeWithoutResult(status -> {
            publisher.publishEvent(new ProductStatusChangedEvent(102L, "SOLD"));
            assertThat(store.findByConditions("cond-a")).as("커밋 전에는 그대로").isPresent();
        });

        assertThat(store.findByConditions("cond-a")).isEmpty();
        assertThat(store.findByConditions("cond-b")).isPresent();
    }

    @Test
    void 롤백되면_지우지_않는다() {
        transactions.executeWithoutResult(status -> {
            publisher.publishEvent(new ProductStatusChangedEvent(102L, "SOLD"));
            status.setRollbackOnly();
        });

        assertThat(store.findByConditions("cond-a")).isPresent();
    }

    @Test
    void 트랜잭션_밖에서_발행하면_바로_지운다() {
        publisher.publishEvent(new ProductStatusChangedEvent(103L, "SOLD"));

        assertThat(store.findByConditions("cond-b")).isEmpty();
        assertThat(store.findByConditions("cond-a")).isPresent();
    }

    @Test
    void 탐색_중에_무효화된_상품이_든_결과는_캐시에_넣지_않는다() {
        long token = store.token();          // 탐색 시작
        store.invalidateProduct(201L);       // 탐색하는 사이에 201번이 팔림

        assertThat(store.putByConditions("cond-c", cached(201L), token)).isFalse();
        assertThat(store.putByConditions("cond-d", cached(202L), token)).isTrue();
        assertThat(store.findByConditions("cond-c")).isEmpty();
    }
}
