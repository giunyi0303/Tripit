USE tripit;

-- 매물 규칙 태그. 매물 제목으로 붙인 태그(바다, 실내, 아이랑 등)를 남긴다. 여러 번 실행해도 된다.
-- 서버를 켤 때와 매물을 등록할 때 채운다. 테이블이 없어도 추천은 동작한다(그때마다 제목으로 계산).
CREATE TABLE IF NOT EXISTS product_tags (
    product_id BIGINT NOT NULL PRIMARY KEY,
    tags VARCHAR(300) NOT NULL,
    rule_version INT NOT NULL,
    tagged_at DATETIME(6) NOT NULL,
    FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE
);
