USE tripit;

-- 기존 listings가 있고 products가 없는 DB에서 실행한다.
RENAME TABLE listings TO products;

-- 이름 변경과 컬럼 추가는 각각 커밋되는 DDL이다.
-- 이름 변경만 성공했다면 이 ALTER 문만 실행해서 마무리한다.
ALTER TABLE products ADD COLUMN version INT NOT NULL DEFAULT 0;
