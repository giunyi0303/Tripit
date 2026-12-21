package com.tripit.course.tag;

import com.tripit.course.product.Product;
import com.tripit.product.ProductRegisteredEvent;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 매물에 규칙 태그를 붙여 product_tags에 남기고, 추천 후보에 태그를 채운다.
 * 제목만으로는 "아쿠아리움"이 실내인지, "서핑"이 바다인지 알 수 없어 선호·피할 취향이 맞지 않던 것을 보완한다.
 * 태그는 매물을 등록할 때와 서버를 켤 때 붙인다. 테이블이 없거나 아직 태그하지 않은 매물은 규칙으로 바로 계산한다.
 */
@Slf4j
@Service
public class ProductTagService {

    private static final int BATCH = 500;

    private final ProductTagMapper mapper;
    private final ProductTagRules rules;
    private final Clock clock;
    /** 테이블이 없다고 한 번 알렸는지. 로그가 매번 쌓이지 않게 한다 */
    private final AtomicBoolean warned = new AtomicBoolean();

    public ProductTagService(ProductTagMapper mapper, ProductTagRules rules, Clock clock) {
        this.mapper = mapper;
        this.rules = rules;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        tagPending();
    }

    /** 매물 등록이 커밋된 뒤 태그한다. 실패해도 매물 등록에는 영향이 없다. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onProductRegistered(ProductRegisteredEvent event) {
        tagPending();
    }

    /** 아직 태그하지 않았거나 규칙 번호가 바뀐 매물을 태그한다. @return 태그한 매물 수 */
    public synchronized int tagPending() {
        int tagged = 0;
        try {
            LocalDateTime now = LocalDateTime.now(clock);
            List<ProductTagRow> pending;
            do {
                pending = mapper.findProductsToTag(rules.version(), BATCH);
                for (ProductTagRow row : pending) {
                    mapper.upsert(row.getProductId(), String.join(",", rules.tagsOf(row.getTitle())), rules.version(), now);
                }
                tagged += pending.size();
            } while (pending.size() == BATCH);
            if (tagged > 0) {
                log.info("product tags ruleVersion={} tagged={}", rules.version(), tagged);
            }
        } catch (DataAccessException e) {
            warnOnce(e);
        }
        return tagged;
    }

    /** 후보 매물에 태그를 채운다. 저장된 태그가 없으면 규칙으로 계산한다. */
    public void fill(List<Product> products) {
        if (products.isEmpty()) {
            return;
        }
        Map<Long, String> stored = new HashMap<>();
        try {
            for (ProductTagRow row : mapper.findTags(products.stream().map(Product::getId).toList())) {
                stored.put(row.getProductId(), row.getTags());
            }
        } catch (DataAccessException e) {
            warnOnce(e);
        }
        for (Product p : products) {
            String tags = stored.get(p.getId());
            p.setTags(tags == null ? rules.tagsOf(p.getTitle())
                    : tags.isEmpty() ? List.of() : Arrays.asList(tags.split(",")));
        }
    }

    private void warnOnce(DataAccessException e) {
        if (warned.compareAndSet(false, true)) {
            log.warn("product_tags 테이블을 쓸 수 없어 제목으로 태그를 계산합니다. db/mysql-product-tags.sql을 실행하세요: {}",
                    e.getMostSpecificCause().getMessage());
        }
    }
}
