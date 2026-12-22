package com.tripit.external.place;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** 사진 없는 매물에 근처 관광지 사진 넣기. TourAPI는 가짜로 둔다. */
@SpringBootTest(properties = "tripit.product-photo.initial-delay=PT1H")
@ActiveProfiles("test")
class ProductPhotoFillerTest {

    private static final String PHOTO = "http://tong.visitkorea.or.kr/cms/resource/1/1_image2_1.jpg";

    @Autowired
    ProductPhotoFiller filler;
    @Autowired
    JdbcTemplate jdbc;
    @MockitoBean
    PlaceClient places;

    @BeforeEach
    @AfterEach
    void clear() {
        jdbc.update("DELETE FROM products");
    }

    private long insert(String region, Double lat, Double lng, String thumbnail) {
        jdbc.update("""
                INSERT INTO products (title, type, region, price, usage_start_at, usage_end_at, capacity, latitude, longitude,
                status, sale_ends_at, created_at, thumbnail_url)
                VALUES ('매물', 'STAY', ?, 10000, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 2, ?, ?, 'ON_SALE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?)
                """, region, lat, lng, thumbnail);
        return jdbc.queryForObject("SELECT MAX(id) FROM products", Long.class);
    }

    private String thumbnail(long id) {
        return jdbc.queryForObject("SELECT thumbnail_url FROM products WHERE id = ?", String.class, id);
    }

    @Test
    void 사진_없는_매물에_근처_관광지_사진을_https로_넣고_있는_사진은_두다() {
        when(places.enabled()).thenReturn(true);
        when(places.nearby(anyDouble(), anyDouble(), anyInt(), eq(PlaceType.ATTRACTION))).thenReturn(List.of(
                new Place("1", PlaceType.ATTRACTION, "사진 없는 곳", 37.8, 128.9, null, null),
                new Place("2", PlaceType.ATTRACTION, "해변", 37.8, 128.9, null, PHOTO)));
        long empty = insert("GANGNEUNG", 37.8, 128.9, null);
        long withPhoto = insert("GANGNEUNG", 37.8, 128.9, "https://example.com/mine.jpg");
        // 좌표가 없으면 같은 지역 매물 좌표의 평균 근처에서 찾는다
        long noCoords = insert("GANGNEUNG", null, null, null);

        filler.fillMissing();

        assertThat(thumbnail(empty)).isEqualTo(PHOTO.replace("http://", "https://"));
        assertThat(thumbnail(noCoords)).isEqualTo(PHOTO.replace("http://", "https://"));
        assertThat(thumbnail(withPhoto)).isEqualTo("https://example.com/mine.jpg");
    }

    @Test
    void 근처에_사진이_없으면_넓혀_찾고_그래도_없으면_다시_부르지_않는다() {
        when(places.enabled()).thenReturn(true);
        when(places.nearby(anyDouble(), anyDouble(), anyInt(), eq(PlaceType.ATTRACTION))).thenReturn(List.of());
        long id = insert("BUSAN", 35.1, 129.0, null);

        filler.fillMissing();
        filler.fillMissing(); // 한 바퀴 끝 (목록이 비어 처음으로)
        filler.fillMissing();

        assertThat(thumbnail(id)).isNull();
        verify(places, times(2)).nearby(anyDouble(), anyDouble(), anyInt(), eq(PlaceType.ATTRACTION));
    }

    @Test
    void TourAPI_키가_없으면_아무것도_하지_않는다() {
        when(places.enabled()).thenReturn(false);
        long id = insert("JEJU", 33.4, 126.5, null);
        filler.fillMissing();
        assertThat(thumbnail(id)).isNull();
    }
}
