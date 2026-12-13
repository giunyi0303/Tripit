USE tripit;

-- 로컬 시연 전용. 계정 비밀번호는 1234이며 이미 등록된 회원과 매물은 덮어쓰지 않는다.
START TRANSACTION;

INSERT INTO members (login_id, password_hash, email, nickname, status, created_at)
SELECT seed.login_id, seed.password_hash, seed.email, seed.nickname, 'ACTIVE', UTC_TIMESTAMP(6)
FROM (
    SELECT 'seller01' AS login_id, '{bcrypt}$2y$10$K.BCWvXdcyUD/3xAdwtj5.3TDDl37pcx2Tk4/I17EevP4Xa/qO6G.' AS password_hash, 'seller01@tripit.example' AS email, '테스트 판매자 1' AS nickname
    UNION ALL SELECT 'seller02', '{bcrypt}$2y$10$1yNqdKrrsiKv8UsjQ2.Yo.7BxzfAs2ap2xTX3kiC3jecJG1LH2rGK', 'seller02@tripit.example', '테스트 판매자 2'
    UNION ALL SELECT 'seller03', '{bcrypt}$2y$10$8AJ4uEyS8AY.reyTZmeKJ.62zWlKz/quqGsJMFJTu.j160QKzrlvO', 'seller03@tripit.example', '테스트 판매자 3'
    UNION ALL SELECT 'seller04', '{bcrypt}$2y$10$yAv3w8ayqFukmQlTFzM5M.0ugZUBnM4YB2YlOIRmeW15dG0tMrQLS', 'seller04@tripit.example', '테스트 판매자 4'
    UNION ALL SELECT 'seller05', '{bcrypt}$2y$10$OGUDXEQ1eLaHNRANTtVMFe2ZaFexYVdLlqWZuDY3vt8ce5qr06gtq', 'seller05@tripit.example', '테스트 판매자 5'
) AS seed
WHERE NOT EXISTS (
    SELECT 1 FROM members m WHERE m.login_id = seed.login_id OR m.email = seed.email
);

INSERT INTO products (
    title, type, region, region_name, price, original_price, capacity, latitude, longitude,
    usage_start_at, usage_end_at, sale_ends_at, status, created_at, seller_id
)
SELECT seed.title, seed.type, seed.region, seed.region_name, seed.price, seed.original_price,
       seed.capacity, seed.latitude, seed.longitude,
       UTC_DATE() + INTERVAL seed.start_days DAY + INTERVAL 6 HOUR,
       UTC_DATE() + INTERVAL seed.start_days DAY + INTERVAL (6 + seed.duration_hours) HOUR,
       UTC_DATE() + INTERVAL (seed.start_days - 1) DAY + INTERVAL 6 HOUR,
       'ON_SALE', UTC_TIMESTAMP(6), m.id
FROM (
    SELECT 'seller01' AS login_id, '강릉 안목 오션뷰 호텔 1박' AS title, 'STAY' AS type, 'GANGNEUNG' AS region, '강릉' AS region_name, 92000 AS price, 150000 AS original_price, 2 AS capacity, 37.773 AS latitude, 128.949 AS longitude, 8 AS start_days, 24 AS duration_hours
    UNION ALL SELECT 'seller02', '부산 광안리 요트 투어 2인', 'EXPERIENCE', 'BUSAN', '부산', 49000, 80000, 2, 35.155, 129.125, 9, 2
    UNION ALL SELECT 'seller03', '제주 성산 일출봉 입장권 2인', 'TICKET', 'JEJU', '제주', 7000, 10000, 2, 33.459, 126.942, 10, 3
    UNION ALL SELECT 'seller04', '부산 해운대 레지던스 1박', 'STAY', 'BUSAN', '부산', 119000, 185000, 3, 35.159, 129.162, 9, 23
    UNION ALL SELECT 'seller05', '제주 애월 감귤 따기 체험 3인', 'EXPERIENCE', 'JEJU', '제주', 27000, 45000, 3, 33.455, 126.329, 11, 2
    UNION ALL SELECT 'seller01', '강릉 교동 도자기 체험 2인', 'EXPERIENCE', 'GANGNEUNG', '강릉', 34000, 56000, 2, 37.756, 128.897, 9, 2
    UNION ALL SELECT 'seller02', '부산 송도 해상케이블카 왕복 2인권', 'TICKET', 'BUSAN', '부산', 24000, 36000, 2, 35.076, 129.023, 10, 3
) AS seed
JOIN members m ON m.login_id = seed.login_id
    AND m.email = CONCAT(seed.login_id, '@tripit.example')
    AND m.status = 'ACTIVE'
WHERE NOT EXISTS (
    SELECT 1 FROM products p WHERE p.seller_id = m.id AND p.title = seed.title
);

COMMIT;
