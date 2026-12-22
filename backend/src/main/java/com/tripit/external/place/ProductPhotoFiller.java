package com.tripit.external.place;

import com.tripit.external.ExternalApiException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 사진 없이 등록된 매물에 TourAPI의 근처 관광지 사진을 넣는다. 화면에서는 "주변 명소" 표시가 붙는다.
 * 1분마다 몇 개씩 처리하고, 근처에 사진이 없던 매물은 서버를 다시 켤 때까지 TourAPI를 다시 부르지 않는다.
 */
@Slf4j
@Component
public class ProductPhotoFiller {

    private static final int BATCH = 10;
    private static final int[] RADII = {3_000, 20_000};

    private final PlaceClient places;
    private final ProductPhotoMapper mapper;
    private final Set<Long> withoutNearbyImage = ConcurrentHashMap.newKeySet();
    private long lastTriedId;

    public ProductPhotoFiller(PlaceClient places, ProductPhotoMapper mapper) {
        this.places = places;
        this.mapper = mapper;
    }

    @Scheduled(initialDelayString = "${tripit.product-photo.initial-delay:PT20S}", fixedDelayString = "${tripit.product-photo.delay:PT1M}")
    public void fillMissing() {
        if (!places.enabled()) {
            return;
        }
        List<ProductPhotoMapper.ProductPoint> targets = mapper.findWithoutPhoto(lastTriedId, BATCH);
        if (targets.isEmpty()) {
            lastTriedId = 0; // 한 바퀴 돌았으면 처음부터 (새 매물이나 다시 판매 중이 된 매물)
            return;
        }
        for (ProductPhotoMapper.ProductPoint target : targets) {
            lastTriedId = target.id();
            if (withoutNearbyImage.contains(target.id())) {
                continue;
            }
            try {
                Optional<String> image = nearbyImage(target);
                if (image.isPresent()) {
                    mapper.setThumbnail(target.id(), image.get());
                } else {
                    withoutNearbyImage.add(target.id());
                }
            } catch (ExternalApiException e) {
                log.info("매물 사진 채우기를 다음에 다시 시도 productId={} error={}", target.id(), e.getMessage());
                lastTriedId = target.id() - 1;
                return;
            }
        }
    }

    /** 가까운 관광지부터 보고 사진이 있는 첫 장소의 사진. 가까이 없으면 더 넓게 찾는다. */
    Optional<String> nearbyImage(ProductPhotoMapper.ProductPoint target) {
        for (int radius : RADII) {
            Optional<String> image = places.nearby(target.lat(), target.lng(), radius, PlaceType.ATTRACTION).stream()
                    .map(Place::imageUrl)
                    .filter(url -> url != null && !url.isBlank())
                    .map(url -> url.replace("http://", "https://"))
                    .findFirst();
            if (image.isPresent()) {
                return image;
            }
        }
        return Optional.empty();
    }
}
