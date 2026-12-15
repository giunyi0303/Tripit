package com.tripit.course.product;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripit.condition.ProductType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** 후보 필터 SQL을 products 컬럼 기준으로 H2(MySQL 모드)에서 확인한다. */
@SpringBootTest
@ActiveProfiles("test")
class CourseProductMapperTest {

    private static final LocalDate DAY1 = LocalDate.of(2026, 12, 26);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 11, 0, 0);

    @Autowired
    CourseProductMapper mapper;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM products");
    }

    private void insert(String title, String region, String status, LocalDateTime start, int people, int price, Integer origin) {
        insert(title, region, status, start, people, price, origin, start.minusHours(1), 37.7);
    }

    private void insert(String title, String region, String status, LocalDateTime start, int people, int price,
                        Integer origin, LocalDateTime saleEndsAt, Double lat) {
        jdbc.update("""
                INSERT INTO products (title, type, region, price, original_price, usage_start_at, usage_end_at,
                                      capacity, latitude, longitude, status, sale_ends_at, created_at)
                VALUES (?, 'EXPERIENCE', ?, ?, ?, ?, ?, ?, ?, 128.8, ?, ?, ?)
                """, title, region, price, origin, start, start.plusHours(2), people, lat, status, saleEndsAt, NOW);
    }

    private CandidateQuery.CandidateQueryBuilder query() {
        return CandidateQuery.builder()
                .status(ProductStatus.ON_SALE)
                .regionCode("GANGNEUNG")
                .from(DAY1.atStartOfDay())
                .to(DAY1.plusDays(2).atStartOfDay())
                .now(NOW)
                .people(2)
                .maxPrice(100_000)
                .types(List.of())
                .limit(30);
    }

    @Test
    void 판매중_기간_인원_예산_지역_조건으로_거른다() {
        LocalDateTime at = DAY1.atTime(10, 0);
        insert("ok", "GANGNEUNG", "ON_SALE", at, 2, 50_000, 100_000);
        insert("인원 여유", "GANGNEUNG", "ON_SALE", at, 4, 50_000, 100_000);
        insert("판매 중지", "GANGNEUNG", "STOPPED", at, 2, 50_000, 100_000);
        insert("기간 밖", "GANGNEUNG", "ON_SALE", at.minusDays(1), 2, 50_000, 100_000);
        insert("인원 부족", "GANGNEUNG", "ON_SALE", at, 1, 50_000, 100_000);
        insert("예산 초과", "GANGNEUNG", "ON_SALE", at, 2, 100_001, 200_000);
        insert("다른 지역", "BUSAN", "ON_SALE", at, 2, 50_000, 100_000);

        List<Product> result = mapper.findCandidates(query().build());

        assertThat(result).extracting(Product::getTitle).containsExactlyInAnyOrder("ok", "인원 여유");
        assertThat(result.get(0).getType()).isEqualTo(ProductType.EXPERIENCE);
        assertThat(result.get(0).getStartAt()).isEqualTo(at);
        assertThat(result.get(0).getLat()).isEqualTo(37.7);
    }

    @Test
    void 판매_마감이_지났거나_위치가_없는_매물은_제외한다() {
        LocalDateTime at = DAY1.atTime(10, 0);
        insert("마감", "GANGNEUNG", "ON_SALE", at, 2, 50_000, 100_000, NOW.minusMinutes(1), 37.7);
        insert("좌표 없음", "GANGNEUNG", "ON_SALE", at, 2, 50_000, 100_000, at, null);
        insert("지역 없음", null, "ON_SALE", at, 2, 50_000, 100_000);

        assertThat(mapper.findCandidates(query().build())).isEmpty();
        assertThat(mapper.findTopRegions(query().regionCode(null).build())).isEmpty();
    }

    @Test
    void 원가가_없거나_판매가보다_낮으면_할인율_0으로_본다() {
        LocalDateTime at = DAY1.atTime(10, 0);
        insert("원가 없음", "GANGNEUNG", "ON_SALE", at, 2, 30_000, null);
        insert("원가가 낮음", "GANGNEUNG", "ON_SALE", at, 2, 40_000, 10_000);

        assertThat(mapper.findCandidates(query().build())).extracting(Product::discountRate).containsExactly(0.0, 0.0);
    }

    @Test
    void 할인율_순으로_limit개만() {
        insert("10%", "GANGNEUNG", "ON_SALE", DAY1.atTime(10, 0), 2, 90_000, 100_000);
        insert("60%", "GANGNEUNG", "ON_SALE", DAY1.atTime(11, 0), 2, 40_000, 100_000);
        insert("30%", "GANGNEUNG", "ON_SALE", DAY1.atTime(12, 0), 2, 70_000, 100_000);

        assertThat(mapper.findCandidates(query().limit(2).build()))
                .extracting(Product::getTitle).containsExactly("60%", "30%");
    }

    @Test
    void 어디든이면_후보_수와_평균_할인율_상위_지역() {
        for (int i = 0; i < 3; i++) {
            insert("부산" + i, "BUSAN", "ON_SALE", DAY1.atTime(9 + i, 0), 2, 50_000, 100_000);
        }
        for (int i = 0; i < 2; i++) {
            insert("제주" + i, "JEJU", "ON_SALE", DAY1.atTime(9 + i, 0), 2, 30_000, 100_000);
            insert("강릉" + i, "GANGNEUNG", "ON_SALE", DAY1.atTime(9 + i, 0), 2, 60_000, 100_000);
        }
        insert("서울", "SEOUL", "ON_SALE", DAY1.atTime(9, 0), 2, 50_000, 100_000);

        assertThat(mapper.findTopRegions(query().regionCode(null).limit(3).build()))
                .extracting(RegionCandidateStat::getRegionCode).containsExactly("BUSAN", "JEJU", "GANGNEUNG");
    }

    @Test
    void 상품_유형_필터() {
        insert("체험", "GANGNEUNG", "ON_SALE", DAY1.atTime(10, 0), 2, 50_000, 100_000);

        assertThat(mapper.findCandidates(query().types(List.of(ProductType.STAY)).build())).isEmpty();
        assertThat(mapper.findCandidates(query().types(List.of(ProductType.EXPERIENCE, ProductType.TICKET)).build())).hasSize(1);
    }

    @Test
    void 지금도_살_수_있는_매물의_version만_조회한다() {
        LocalDateTime at = DAY1.atTime(10, 0);
        insert("판매 중", "GANGNEUNG", "ON_SALE", at, 2, 50_000, 100_000);
        insert("판매 중지", "GANGNEUNG", "STOPPED", at, 2, 50_000, 100_000);
        insert("마감", "GANGNEUNG", "ON_SALE", at, 2, 50_000, 100_000, NOW.minusMinutes(1), 37.7);
        List<Long> ids = jdbc.queryForList("SELECT id FROM products ORDER BY id", Long.class);

        List<Product> sellable = mapper.findSellableVersions(ids, ProductStatus.ON_SALE, NOW);

        assertThat(sellable).extracting(Product::getId).containsExactly(ids.get(0));
    }
}
