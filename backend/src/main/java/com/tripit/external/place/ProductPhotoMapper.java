package com.tripit.external.place;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 사진이 없는 매물에 근처 관광지 사진을 채우는 데만 쓴다 (ProductPhotoFiller). */
@Mapper
public interface ProductPhotoMapper {

    /**
     * 사진이 없는 판매 중 매물. 좌표가 없으면 같은 지역 매물 좌표의 평균을 쓰고, 그것도 없으면 빠진다.
     *
     * @param afterId 이 번호보다 큰 매물부터 (이미 찾아봤지만 사진이 없던 매물을 건너뛴다)
     */
    List<ProductPoint> findWithoutPhoto(@Param("afterId") long afterId, @Param("limit") int limit);

    /** 그사이 판매자가 사진을 넣었으면 덮어쓰지 않는다. */
    int setThumbnail(@Param("id") long id, @Param("url") String url);

    record ProductPoint(long id, double lat, double lng) {
    }
}
