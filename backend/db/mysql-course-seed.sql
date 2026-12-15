USE tripit;

-- 코스 추천 시연과 품질 측정용 매물. mysql-demo-seed.sql과 별도로 필요할 때만 실행한다.
-- 강릉, 부산, 제주의 매물 72종을 6일 간격으로 3번씩, 실행일 3일 뒤부터 20일 뒤까지 216건 넣는다.
-- 장소 이름과 가격은 지어낸 값이다. 판매자는 course01~course03이고 비밀번호는 1234다.
-- 다시 실행하면 판매가 모두 끝난 매물만 실행일 기준으로 새로 넣는다.
START TRANSACTION;

INSERT INTO members (login_id, password_hash, email, nickname, status, created_at)
SELECT seed.login_id, '{bcrypt}$2y$10$K.BCWvXdcyUD/3xAdwtj5.3TDDl37pcx2Tk4/I17EevP4Xa/qO6G.',
       CONCAT(seed.login_id, '@tripit.example'), seed.nickname, 'ACTIVE', UTC_TIMESTAMP(6)
FROM (
    SELECT 'course01' AS login_id, '코스 판매자 1' AS nickname
    UNION ALL SELECT 'course02', '코스 판매자 2'
    UNION ALL SELECT 'course03', '코스 판매자 3'
) AS seed
WHERE NOT EXISTS (
    SELECT 1 FROM members m
    WHERE m.login_id = seed.login_id OR m.email = CONCAT(seed.login_id, '@tripit.example')
);

-- 홈은 최근 등록순이므로 등록 시각을 하루 앞으로 두어 기존 시연 매물이 먼저 보이게 한다.
INSERT INTO products (
    title, type, region, region_name, price, original_price, capacity, latitude, longitude,
    usage_start_at, usage_end_at, sale_ends_at, status, created_at, seller_id
)
SELECT seed.title, seed.type, seed.region, seed.region_name,
       ROUND(seed.price * (0.94 + 0.06 * round_no.n) / 1000) * 1000, seed.original_price,
       seed.capacity, seed.latitude, seed.longitude,
       UTC_DATE() + INTERVAL (3 + seed.start_offset + 6 * round_no.n) DAY + INTERVAL (seed.start_hour - 9) HOUR,
       UTC_DATE() + INTERVAL (3 + seed.start_offset + 6 * round_no.n) DAY + INTERVAL (seed.start_hour - 9 + seed.duration_hours) HOUR,
       UTC_DATE() + INTERVAL (2 + seed.start_offset + 6 * round_no.n) DAY + INTERVAL 6 HOUR,
       'ON_SALE', UTC_TIMESTAMP(6) - INTERVAL 1 DAY, m.id
FROM (
    SELECT 'course01' AS login_id, '강릉 경포 오션뷰 호텔 1박' AS title, 'STAY' AS type, 'GANGNEUNG' AS region, '강릉' AS region_name, 98000 AS price, 160000 AS original_price, 2 AS capacity, 37.8055 AS latitude, 128.908 AS longitude, 0 AS start_offset, 15 AS start_hour, 20 AS duration_hours
    UNION ALL SELECT 'course02', '강릉 안목 바다 앞 게스트하우스 1박', 'STAY', 'GANGNEUNG', '강릉', 52000, 80000, 2, 37.7718, 128.9478, 1, 15, 20
    UNION ALL SELECT 'course03', '강릉 강문 해변 리조트 1박', 'STAY', 'GANGNEUNG', '강릉', 135000, 210000, 4, 37.7952, 128.918, 2, 15, 20
    UNION ALL SELECT 'course01', '강릉 주문진 바다 펜션 1박', 'STAY', 'GANGNEUNG', '강릉', 79000, 130000, 3, 37.8935, 128.829, 3, 15, 20
    UNION ALL SELECT 'course02', '강릉 정동진 일출 오션 호텔 2박', 'STAY', 'GANGNEUNG', '강릉', 168000, 280000, 2, 37.6893, 129.0335, 4, 15, 44
    UNION ALL SELECT 'course03', '강릉역 비즈니스 호텔 1박', 'STAY', 'GANGNEUNG', '강릉', 64000, 95000, 2, 37.7645, 128.8995, 5, 15, 20
    UNION ALL SELECT 'course01', '강릉 사천 해변 풀빌라 1박', 'STAY', 'GANGNEUNG', '강릉', 189000, 320000, 4, 37.84, 128.875, 0, 15, 20
    UNION ALL SELECT 'course02', '강릉 초당 소나무숲 힐링 스테이 1박', 'STAY', 'GANGNEUNG', '강릉', 88000, 140000, 2, 37.791, 128.914, 1, 15, 20
    UNION ALL SELECT 'course03', '강릉 오죽헌 한옥 스테이 1박', 'STAY', 'GANGNEUNG', '강릉', 105000, 170000, 3, 37.779, 128.8775, 2, 15, 20
    UNION ALL SELECT 'course01', '강릉 연곡 솔숲 글램핑 1박', 'STAY', 'GANGNEUNG', '강릉', 92000, 150000, 4, 37.862, 128.85, 3, 15, 20
    UNION ALL SELECT 'course02', '강릉 경포 서핑 강습 2인', 'EXPERIENCE', 'GANGNEUNG', '강릉', 62000, 110000, 2, 37.804, 128.909, 0, 13, 2
    UNION ALL SELECT 'course03', '강릉 초당 두부 미식 쿠킹 클래스 2인', 'EXPERIENCE', 'GANGNEUNG', '강릉', 38000, 60000, 2, 37.7905, 128.915, 1, 10, 2
    UNION ALL SELECT 'course01', '강릉 안목 카페 로스팅 클래스 2인', 'EXPERIENCE', 'GANGNEUNG', '강릉', 44000, 70000, 2, 37.7725, 128.947, 2, 16, 2
    UNION ALL SELECT 'course02', '강릉 정동진 해안 레일바이크 4인', 'EXPERIENCE', 'GANGNEUNG', '강릉', 26000, 40000, 4, 37.691, 129.034, 3, 14, 1
    UNION ALL SELECT 'course03', '강릉 대관령 숲길 트레킹 가이드 3인', 'EXPERIENCE', 'GANGNEUNG', '강릉', 33000, 60000, 3, 37.718, 128.79, 4, 9, 3
    UNION ALL SELECT 'course01', '강릉 오죽헌 한옥 다도 체험 2인', 'EXPERIENCE', 'GANGNEUNG', '강릉', 29000, 45000, 2, 37.7795, 128.878, 5, 11, 1
    UNION ALL SELECT 'course02', '강릉 주문진 바다 요트 투어 2인', 'EXPERIENCE', 'GANGNEUNG', '강릉', 71000, 120000, 2, 37.892, 128.831, 0, 16, 2
    UNION ALL SELECT 'course03', '강릉 선교장 한복 역사 산책 3인', 'EXPERIENCE', 'GANGNEUNG', '강릉', 36000, 55000, 3, 37.7867, 128.885, 1, 13, 2
    UNION ALL SELECT 'course01', '강릉 경포 미디어아트 전시 입장권 2인', 'TICKET', 'GANGNEUNG', '강릉', 24000, 34000, 2, 37.7963, 128.8985, 2, 17, 2
    UNION ALL SELECT 'course02', '강릉 경포 아쿠아리움 입장권 3인', 'TICKET', 'GANGNEUNG', '강릉', 31000, 48000, 3, 37.7905, 128.896, 3, 10, 2
    UNION ALL SELECT 'course03', '강릉 정동진 조각공원 입장권 2인', 'TICKET', 'GANGNEUNG', '강릉', 13000, 20000, 2, 37.685, 129.04, 4, 11, 2
    UNION ALL SELECT 'course01', '강릉 경포 온천 스파 이용권 2인', 'TICKET', 'GANGNEUNG', '강릉', 42000, 64000, 2, 37.801, 128.903, 5, 18, 2
    UNION ALL SELECT 'course02', '강릉 해안 야경 전망대 입장권 2인', 'TICKET', 'GANGNEUNG', '강릉', 9000, 14000, 2, 37.7735, 128.944, 0, 19, 1
    UNION ALL SELECT 'course03', '강릉 사천 목공예 미술관 입장권 4인', 'TICKET', 'GANGNEUNG', '강릉', 20000, 32000, 4, 37.838, 128.87, 1, 14, 2
    UNION ALL SELECT 'course01', '부산 해운대 오션뷰 호텔 1박', 'STAY', 'BUSAN', '부산', 142000, 230000, 2, 35.1587, 129.1604, 0, 15, 20
    UNION ALL SELECT 'course02', '부산 광안리 야경 호텔 1박', 'STAY', 'BUSAN', '부산', 118000, 180000, 2, 35.1532, 129.1187, 1, 15, 20
    UNION ALL SELECT 'course03', '부산 송정 서핑 게스트하우스 1박', 'STAY', 'BUSAN', '부산', 48000, 75000, 2, 35.1786, 129.1997, 2, 15, 20
    UNION ALL SELECT 'course01', '부산 서면 시티 호텔 1박', 'STAY', 'BUSAN', '부산', 69000, 110000, 2, 35.1577, 129.0595, 3, 15, 20
    UNION ALL SELECT 'course02', '부산 남포동 시장 앞 호텔 2박', 'STAY', 'BUSAN', '부산', 128000, 210000, 3, 35.0979, 129.0346, 4, 15, 44
    UNION ALL SELECT 'course03', '부산 송도 바다 레지던스 1박', 'STAY', 'BUSAN', '부산', 87000, 140000, 3, 35.0757, 129.0168, 5, 15, 20
    UNION ALL SELECT 'course01', '부산 영도 흰여울 바다 스테이 1박', 'STAY', 'BUSAN', '부산', 94000, 150000, 2, 35.079, 129.045, 0, 15, 20
    UNION ALL SELECT 'course02', '부산 기장 힐링 리조트 1박', 'STAY', 'BUSAN', '부산', 199000, 330000, 4, 35.189, 129.225, 1, 15, 20
    UNION ALL SELECT 'course03', '부산역 비즈니스 호텔 1박', 'STAY', 'BUSAN', '부산', 58000, 90000, 2, 35.1151, 129.0415, 2, 15, 20
    UNION ALL SELECT 'course01', '부산 다대포 해변 펜션 1박', 'STAY', 'BUSAN', '부산', 83000, 135000, 4, 35.0465, 128.966, 3, 15, 20
    UNION ALL SELECT 'course02', '부산 송정 해변 서핑 강습 2인', 'EXPERIENCE', 'BUSAN', '부산', 59000, 100000, 2, 35.179, 129.2005, 0, 13, 2
    UNION ALL SELECT 'course03', '부산 광안리 야경 요트 투어 3인', 'EXPERIENCE', 'BUSAN', '부산', 66000, 105000, 3, 35.1535, 129.125, 1, 19, 1
    UNION ALL SELECT 'course01', '부산 서면 미식 쿠킹 클래스 2인', 'EXPERIENCE', 'BUSAN', '부산', 47000, 78000, 2, 35.157, 129.06, 2, 16, 2
    UNION ALL SELECT 'course02', '부산 감천 골목 도자기 공방 체험 2인', 'EXPERIENCE', 'BUSAN', '부산', 32000, 52000, 2, 35.0975, 129.0106, 3, 14, 2
    UNION ALL SELECT 'course03', '부산 해운대 바다 스냅 촬영 2인', 'EXPERIENCE', 'BUSAN', '부산', 55000, 90000, 2, 35.16, 129.166, 4, 10, 1
    UNION ALL SELECT 'course01', '부산 전포 카페 디저트 클래스 2인', 'EXPERIENCE', 'BUSAN', '부산', 39000, 62000, 2, 35.1556, 129.064, 5, 11, 2
    UNION ALL SELECT 'course02', '부산 태종대 해안 트레킹 가이드 4인', 'EXPERIENCE', 'BUSAN', '부산', 34000, 60000, 4, 35.053, 129.087, 0, 9, 3
    UNION ALL SELECT 'course03', '부산 자갈치 시장 미식 투어 2인', 'EXPERIENCE', 'BUSAN', '부산', 43000, 70000, 2, 35.0966, 129.0305, 1, 17, 2
    UNION ALL SELECT 'course01', '부산 해운대 아쿠아리움 입장권 3인', 'TICKET', 'BUSAN', '부산', 48000, 75000, 3, 35.1593, 129.161, 2, 10, 2
    UNION ALL SELECT 'course02', '부산 용두산 야경 전망대 입장권 2인', 'TICKET', 'BUSAN', '부산', 11000, 18000, 2, 35.1006, 129.0326, 3, 19, 1
    UNION ALL SELECT 'course03', '부산 해운대 온천 스파 이용권 2인', 'TICKET', 'BUSAN', '부산', 39000, 60000, 2, 35.163, 129.163, 4, 17, 3
    UNION ALL SELECT 'course01', '부산 기장 테마파크 이용권 2인', 'TICKET', 'BUSAN', '부산', 62000, 94000, 2, 35.196, 129.213, 5, 12, 5
    UNION ALL SELECT 'course02', '부산 센텀 미디어아트 전시 입장권 2인', 'TICKET', 'BUSAN', '부산', 22000, 36000, 2, 35.169, 129.13, 0, 14, 2
    UNION ALL SELECT 'course03', '부산 영도 해양 전시관 입장권 4인', 'TICKET', 'BUSAN', '부산', 16000, 24000, 4, 35.0785, 129.0803, 1, 11, 2
    UNION ALL SELECT 'course01', '제주시 바다 호텔 1박', 'STAY', 'JEJU', '제주', 84000, 130000, 2, 33.516, 126.526, 0, 15, 20
    UNION ALL SELECT 'course02', '제주 애월 오션뷰 펜션 1박', 'STAY', 'JEJU', '제주', 112000, 180000, 3, 33.463, 126.311, 1, 15, 20
    UNION ALL SELECT 'course03', '제주 함덕 해변 리조트 1박', 'STAY', 'JEJU', '제주', 149000, 240000, 4, 33.543, 126.669, 2, 15, 20
    UNION ALL SELECT 'course01', '제주 성산 일출 오션 호텔 1박', 'STAY', 'JEJU', '제주', 103000, 165000, 2, 33.461, 126.93, 3, 15, 20
    UNION ALL SELECT 'course02', '제주 중문 리조트 2박', 'STAY', 'JEJU', '제주', 268000, 450000, 4, 33.248, 126.412, 4, 15, 44
    UNION ALL SELECT 'course03', '제주 서귀포 시티 호텔 1박', 'STAY', 'JEJU', '제주', 66000, 100000, 2, 33.247, 126.565, 5, 15, 20
    UNION ALL SELECT 'course01', '제주 협재 바다 게스트하우스 1박', 'STAY', 'JEJU', '제주', 49000, 78000, 2, 33.394, 126.24, 0, 15, 20
    UNION ALL SELECT 'course02', '제주 월정리 카페 거리 스테이 1박', 'STAY', 'JEJU', '제주', 91000, 145000, 2, 33.556, 126.796, 1, 15, 20
    UNION ALL SELECT 'course03', '제주 표선 풀빌라 1박', 'STAY', 'JEJU', '제주', 210000, 350000, 4, 33.326, 126.834, 2, 15, 20
    UNION ALL SELECT 'course01', '제주 조천 한옥 힐링 스테이 1박', 'STAY', 'JEJU', '제주', 120000, 195000, 3, 33.533, 126.635, 3, 15, 20
    UNION ALL SELECT 'course02', '제주 중문 해변 서핑 강습 2인', 'EXPERIENCE', 'JEJU', '제주', 64000, 110000, 2, 33.244, 126.411, 0, 13, 2
    UNION ALL SELECT 'course03', '제주 애월 카페 디저트 클래스 2인', 'EXPERIENCE', 'JEJU', '제주', 41000, 65000, 2, 33.462, 126.315, 1, 16, 2
    UNION ALL SELECT 'course01', '제주 한라산 숲길 트레킹 가이드 3인', 'EXPERIENCE', 'JEJU', '제주', 57000, 96000, 3, 33.385, 126.62, 2, 9, 4
    UNION ALL SELECT 'course02', '제주 조천 승마 체험 2인', 'EXPERIENCE', 'JEJU', '제주', 46000, 76000, 2, 33.45, 126.68, 3, 11, 1
    UNION ALL SELECT 'course03', '제주 서귀포 바다 요트 투어 2인', 'EXPERIENCE', 'JEJU', '제주', 73000, 120000, 2, 33.24, 126.56, 4, 17, 2
    UNION ALL SELECT 'course01', '제주 협재 바다 카약 체험 2인', 'EXPERIENCE', 'JEJU', '제주', 35000, 56000, 2, 33.3945, 126.2395, 5, 14, 2
    UNION ALL SELECT 'course02', '제주 성산 해녀 해산물 미식 체험 2인', 'EXPERIENCE', 'JEJU', '제주', 52000, 84000, 2, 33.46, 126.935, 0, 10, 2
    UNION ALL SELECT 'course03', '제주 표선 전통 마을 역사 해설 4인', 'EXPERIENCE', 'JEJU', '제주', 28000, 46000, 4, 33.389, 126.8, 1, 13, 2
    UNION ALL SELECT 'course01', '제주 성산 아쿠아리움 입장권 2인', 'TICKET', 'JEJU', '제주', 54000, 82000, 2, 33.432, 126.927, 2, 10, 3
    UNION ALL SELECT 'course02', '제주 서귀포 귤밭 식물원 입장권 3인', 'TICKET', 'JEJU', '제주', 18000, 30000, 3, 33.255, 126.55, 3, 14, 2
    UNION ALL SELECT 'course03', '제주 중문 온천 스파 이용권 2인', 'TICKET', 'JEJU', '제주', 45000, 72000, 2, 33.25, 126.41, 4, 17, 3
    UNION ALL SELECT 'course01', '제주 애월 야경 빛 정원 입장권 2인', 'TICKET', 'JEJU', '제주', 23000, 36000, 2, 33.44, 126.36, 5, 18, 2
    UNION ALL SELECT 'course02', '제주 조천 돌문화 역사 공원 입장권 4인', 'TICKET', 'JEJU', '제주', 14000, 20000, 4, 33.448, 126.659, 0, 11, 2
    UNION ALL SELECT 'course03', '제주 안덕 미디어아트 전시 입장권 2인', 'TICKET', 'JEJU', '제주', 21000, 34000, 2, 33.29, 126.37, 1, 15, 2
) AS seed
CROSS JOIN (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2) AS round_no
JOIN members m ON m.login_id = seed.login_id
    AND m.email = CONCAT(seed.login_id, '@tripit.example')
    AND m.status = 'ACTIVE'
WHERE NOT EXISTS (
    SELECT 1 FROM products p
    WHERE p.seller_id = m.id AND p.title = seed.title
    AND p.status = 'ON_SALE' AND p.sale_ends_at > UTC_TIMESTAMP(6)
);

-- 매물 사진
-- 한국관광공사 TourAPI에서 매물 근처의 관광지(해변, 공원, 거리 등)를 검색해 고른 사진이다 (공공누리 제1유형, 출처 표시).
-- 실제 업체로 오해하지 않도록 숙소, 음식점, 체험 업체 사진은 쓰지 않았다. 매물 자체의 사진이 아니므로 화면에 "근처 장소"라고 알린다.
UPDATE products p
JOIN members m ON m.id = p.seller_id AND m.login_id IN ('course01', 'course02', 'course03')
JOIN (
    SELECT '강릉 경포 서핑 강습 2인' AS title, 'https://tong.visitkorea.or.kr/cms/resource/32/4119532_image2_1.jpg' AS url
    UNION ALL SELECT '강릉 대관령 숲길 트레킹 가이드 3인', 'https://tong.visitkorea.or.kr/cms/resource/50/3516850_image2_1.jpg'
    UNION ALL SELECT '강릉 선교장 한복 역사 산책 3인', 'https://tong.visitkorea.or.kr/cms/resource/27/4058927_image2_1.jpg'
    UNION ALL SELECT '강릉 안목 카페 로스팅 클래스 2인', 'https://tong.visitkorea.or.kr/cms/resource/39/4145139_image2_1.jpg'
    UNION ALL SELECT '강릉 오죽헌 한옥 다도 체험 2인', 'https://tong.visitkorea.or.kr/cms/resource/00/4145200_image2_1.jpg'
    UNION ALL SELECT '강릉 정동진 해안 레일바이크 4인', 'https://tong.visitkorea.or.kr/cms/resource/12/4093712_image2_1.jpg'
    UNION ALL SELECT '강릉 주문진 바다 요트 투어 2인', 'https://tong.visitkorea.or.kr/cms/resource/26/3332326_image2_1.jpg'
    UNION ALL SELECT '강릉 초당 두부 미식 쿠킹 클래스 2인', 'https://tong.visitkorea.or.kr/cms/resource/65/4132065_image2_1.jpeg'
    UNION ALL SELECT '강릉 강문 해변 리조트 1박', 'https://tong.visitkorea.or.kr/cms/resource/52/4120552_image2_1.jpg'
    UNION ALL SELECT '강릉 경포 오션뷰 호텔 1박', 'https://tong.visitkorea.or.kr/cms/resource/89/4145189_image2_1.jpg'
    UNION ALL SELECT '강릉 사천 해변 풀빌라 1박', 'https://tong.visitkorea.or.kr/cms/resource/12/4120512_image2_1.jpg'
    UNION ALL SELECT '강릉 안목 바다 앞 게스트하우스 1박', 'https://tong.visitkorea.or.kr/cms/resource/93/4132093_image2_1.jpeg'
    UNION ALL SELECT '강릉 연곡 솔숲 글램핑 1박', 'https://tong.visitkorea.or.kr/cms/resource/46/4132046_image2_1.jpeg'
    UNION ALL SELECT '강릉 오죽헌 한옥 스테이 1박', 'https://tong.visitkorea.or.kr/cms/resource/59/4120559_image2_1.jpg'
    UNION ALL SELECT '강릉 정동진 일출 오션 호텔 2박', 'https://tong.visitkorea.or.kr/cms/resource/82/3534482_image2_1.jpg'
    UNION ALL SELECT '강릉 주문진 바다 펜션 1박', 'https://tong.visitkorea.or.kr/cms/resource/97/4120497_image2_1.jpg'
    UNION ALL SELECT '강릉 초당 소나무숲 힐링 스테이 1박', 'https://tong.visitkorea.or.kr/cms/resource/38/4136338_image2_1.jpg'
    UNION ALL SELECT '강릉역 비즈니스 호텔 1박', 'https://tong.visitkorea.or.kr/cms/resource/93/3557693_image2_1.jpg'
    UNION ALL SELECT '강릉 경포 미디어아트 전시 입장권 2인', 'https://tong.visitkorea.or.kr/cms/resource_photo/50/4118550_image2_1.jpg'
    UNION ALL SELECT '강릉 경포 아쿠아리움 입장권 3인', 'https://tong.visitkorea.or.kr/cms/resource/19/3492919_image2_1.jpg'
    UNION ALL SELECT '강릉 경포 온천 스파 이용권 2인', 'https://tong.visitkorea.or.kr/cms/resource/04/4136304_image2_1.jpg'
    UNION ALL SELECT '강릉 사천 목공예 미술관 입장권 4인', 'https://tong.visitkorea.or.kr/cms/resource_photo/65/4118565_image2_1.jpg'
    UNION ALL SELECT '강릉 정동진 조각공원 입장권 2인', 'https://tong.visitkorea.or.kr/cms/resource/74/4145174_image2_1.jpg'
    UNION ALL SELECT '강릉 해안 야경 전망대 입장권 2인', 'https://tong.visitkorea.or.kr/cms/resource/32/4119532_image2_1.jpg'
    UNION ALL SELECT '부산 감천 골목 도자기 공방 체험 2인', 'https://tong.visitkorea.or.kr/cms/resource/92/3561492_image2_1.jpg'
    UNION ALL SELECT '부산 광안리 야경 요트 투어 3인', 'https://tong.visitkorea.or.kr/cms/resource_photo/46/4140046_image2_1.JPG'
    UNION ALL SELECT '부산 서면 미식 쿠킹 클래스 2인', 'https://tong.visitkorea.or.kr/cms/resource/33/3496933_image2_1.jpg'
    UNION ALL SELECT '부산 송정 해변 서핑 강습 2인', 'https://tong.visitkorea.or.kr/cms/resource/22/3495922_image2_1.jpg'
    UNION ALL SELECT '부산 자갈치 시장 미식 투어 2인', 'https://tong.visitkorea.or.kr/cms/resource/06/3561506_image2_1.jpg'
    UNION ALL SELECT '부산 전포 카페 디저트 클래스 2인', 'https://tong.visitkorea.or.kr/cms/resource/60/3496960_image2_1.jpg'
    UNION ALL SELECT '부산 태종대 해안 트레킹 가이드 4인', 'https://tong.visitkorea.or.kr/cms/resource/83/3506383_image2_1.jpg'
    UNION ALL SELECT '부산 해운대 바다 스냅 촬영 2인', 'https://tong.visitkorea.or.kr/cms/resource/62/4105462_image2_1.JPG'
    UNION ALL SELECT '부산 광안리 야경 호텔 1박', 'https://tong.visitkorea.or.kr/cms/resource/24/4130124_image2_1.jpg'
    UNION ALL SELECT '부산 기장 힐링 리조트 1박', 'https://tong.visitkorea.or.kr/cms/resource/81/3561181_image2_1.jpg'
    UNION ALL SELECT '부산 남포동 시장 앞 호텔 2박', 'https://tong.visitkorea.or.kr/cms/resource/11/4130211_image2_1.jpg'
    UNION ALL SELECT '부산 다대포 해변 펜션 1박', 'https://tong.visitkorea.or.kr/cms/resource/08/3506208_image2_1.jpg'
    UNION ALL SELECT '부산 서면 시티 호텔 1박', 'https://tong.visitkorea.or.kr/cms/resource/89/3561189_image2_1.jpg'
    UNION ALL SELECT '부산 송도 바다 레지던스 1박', 'https://tong.visitkorea.or.kr/cms/resource/82/3495882_image2_1.jpg'
    UNION ALL SELECT '부산 송정 서핑 게스트하우스 1박', 'https://tong.visitkorea.or.kr/cms/resource/54/4130254_image2_1.jpg'
    UNION ALL SELECT '부산 영도 흰여울 바다 스테이 1박', 'https://tong.visitkorea.or.kr/cms/resource/94/4130194_image2_1.jpg'
    UNION ALL SELECT '부산 해운대 오션뷰 호텔 1박', 'https://tong.visitkorea.or.kr/cms/resource/47/4105447_image2_1.jpg'
    UNION ALL SELECT '부산역 비즈니스 호텔 1박', 'https://tong.visitkorea.or.kr/cms/resource/25/3454125_image2_1.JPG'
    UNION ALL SELECT '부산 기장 테마파크 이용권 2인', 'https://tong.visitkorea.or.kr/cms/resource/92/3561492_image2_1.jpg'
    UNION ALL SELECT '부산 센텀 미디어아트 전시 입장권 2인', 'https://tong.visitkorea.or.kr/cms/resource/92/3561492_image2_1.jpg'
    UNION ALL SELECT '부산 영도 해양 전시관 입장권 4인', 'https://tong.visitkorea.or.kr/cms/resource/68/3498668_image2_1.jpg'
    UNION ALL SELECT '부산 용두산 야경 전망대 입장권 2인', 'https://tong.visitkorea.or.kr/cms/resource/34/3494834_image2_1.jpg'
    UNION ALL SELECT '부산 해운대 아쿠아리움 입장권 3인', 'https://tong.visitkorea.or.kr/cms/resource/48/3412848_image2_1.jpg'
    UNION ALL SELECT '부산 해운대 온천 스파 이용권 2인', 'https://tong.visitkorea.or.kr/cms/resource/99/3546099_image2_1.jpg'
    UNION ALL SELECT '제주 서귀포 바다 요트 투어 2인', 'https://tong.visitkorea.or.kr/cms/resource/24/4072824_image2_1.jpg'
    UNION ALL SELECT '제주 성산 해녀 해산물 미식 체험 2인', 'https://tong.visitkorea.or.kr/cms/resource_photo/26/3052926_image2_1.jpg'
    UNION ALL SELECT '제주 애월 카페 디저트 클래스 2인', 'https://tong.visitkorea.or.kr/cms/resource/23/4145723_image2_1.jpg'
    UNION ALL SELECT '제주 조천 승마 체험 2인', 'https://tong.visitkorea.or.kr/cms/resource/90/4130890_image2_1.jpg'
    UNION ALL SELECT '제주 중문 해변 서핑 강습 2인', 'https://tong.visitkorea.or.kr/cms/resource/13/3552513_image2_1.jpg'
    UNION ALL SELECT '제주 표선 전통 마을 역사 해설 4인', 'https://tong.visitkorea.or.kr/cms/resource/86/4189186_image2_1.jpg'
    UNION ALL SELECT '제주 한라산 숲길 트레킹 가이드 3인', 'https://tong.visitkorea.or.kr/cms/resource/15/3552115_image2_1.jpg'
    UNION ALL SELECT '제주 협재 바다 카약 체험 2인', 'https://tong.visitkorea.or.kr/cms/resource/66/3096066_image2_1.jpg'
    UNION ALL SELECT '제주 서귀포 시티 호텔 1박', 'https://tong.visitkorea.or.kr/cms/resource/26/4114726_image2_1.jpg'
    UNION ALL SELECT '제주 성산 일출 오션 호텔 1박', 'https://tong.visitkorea.or.kr/cms/resource/34/3355634_image2_1.jpg'
    UNION ALL SELECT '제주 애월 오션뷰 펜션 1박', 'https://tong.visitkorea.or.kr/cms/resource/87/4234487_image2_1.jpg'
    UNION ALL SELECT '제주 월정리 카페 거리 스테이 1박', 'https://tong.visitkorea.or.kr/cms/resource/93/4075293_image2_1.jpg'
    UNION ALL SELECT '제주 조천 한옥 힐링 스테이 1박', 'https://tong.visitkorea.or.kr/cms/resource/11/4145611_image2_1.jpg'
    UNION ALL SELECT '제주 중문 리조트 2박', 'https://tong.visitkorea.or.kr/cms/resource/91/3556191_image2_1.jpg'
    UNION ALL SELECT '제주 표선 풀빌라 1박', 'https://tong.visitkorea.or.kr/cms/resource/84/4094984_image2_1.jpg'
    UNION ALL SELECT '제주 함덕 해변 리조트 1박', 'https://tong.visitkorea.or.kr/cms/resource/06/4109106_image2_1.JPG'
    UNION ALL SELECT '제주 협재 바다 게스트하우스 1박', 'https://tong.visitkorea.or.kr/cms/resource/75/3553775_image2_1.jpg'
    UNION ALL SELECT '제주시 바다 호텔 1박', 'https://tong.visitkorea.or.kr/cms/resource/64/4146764_image2_1.jpg'
    UNION ALL SELECT '제주 서귀포 귤밭 식물원 입장권 3인', 'https://tong.visitkorea.or.kr/cms/resource/61/3536261_image2_1.jpg'
    UNION ALL SELECT '제주 성산 아쿠아리움 입장권 2인', 'https://tong.visitkorea.or.kr/cms/resource/00/3550600_image2_1.jpg'
    UNION ALL SELECT '제주 안덕 미디어아트 전시 입장권 2인', 'https://tong.visitkorea.or.kr/cms/resource/10/3023810_image2_1.jpg'
    UNION ALL SELECT '제주 애월 야경 빛 정원 입장권 2인', 'https://tong.visitkorea.or.kr/cms/resource/23/4145723_image2_1.jpg'
    UNION ALL SELECT '제주 조천 돌문화 역사 공원 입장권 4인', 'https://tong.visitkorea.or.kr/cms/resource/90/4130890_image2_1.jpg'
    UNION ALL SELECT '제주 중문 온천 스파 이용권 2인', 'https://tong.visitkorea.or.kr/cms/resource/13/3552513_image2_1.jpg'
) AS photo ON photo.title = p.title
SET p.thumbnail_url = photo.url
WHERE p.thumbnail_url IS NULL;

COMMIT;
