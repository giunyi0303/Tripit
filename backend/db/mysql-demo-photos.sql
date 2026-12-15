USE tripit;

-- mysql-demo-seed.sql 매물 7건에 사진을 넣는다. 사진이 이미 있는 매물은 바꾸지 않으므로 여러 번 실행해도 된다.
-- 한국관광공사 TourAPI에서 매물 근처의 관광지(해변, 공원, 거리 등)를 검색해 고른 사진이다 (공공누리 제1유형, 출처 표시).
-- 실제 업체로 오해하지 않도록 숙소, 음식점, 체험 업체 사진은 쓰지 않았다. 매물 자체의 사진이 아니므로 화면에 "근처 장소"라고 알린다.
UPDATE products p
JOIN members m ON m.id = p.seller_id AND m.login_id IN ('seller01', 'seller02', 'seller03', 'seller04', 'seller05')
JOIN (
    SELECT '강릉 교동 도자기 체험 2인' AS title, 'https://tong.visitkorea.or.kr/cms/resource/32/4119532_image2_1.jpg' AS url
    UNION ALL SELECT '강릉 안목 오션뷰 호텔 1박', 'https://tong.visitkorea.or.kr/cms/resource/39/4145139_image2_1.jpg'
    UNION ALL SELECT '부산 광안리 요트 투어 2인', 'https://tong.visitkorea.or.kr/cms/resource_photo/46/4140046_image2_1.JPG'
    UNION ALL SELECT '부산 해운대 레지던스 1박', 'https://tong.visitkorea.or.kr/cms/resource/62/4105462_image2_1.JPG'
    UNION ALL SELECT '부산 송도 해상케이블카 왕복 2인권', 'https://tong.visitkorea.or.kr/cms/resource/82/3495882_image2_1.jpg'
    UNION ALL SELECT '제주 애월 감귤 따기 체험 3인', 'https://tong.visitkorea.or.kr/cms/resource/23/4145723_image2_1.jpg'
    UNION ALL SELECT '제주 성산 일출봉 입장권 2인', 'https://tong.visitkorea.or.kr/cms/resource_photo/26/3052926_image2_1.jpg'
) AS photo ON photo.title = p.title
SET p.thumbnail_url = photo.url
WHERE p.thumbnail_url IS NULL;
