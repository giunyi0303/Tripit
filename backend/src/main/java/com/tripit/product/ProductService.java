package com.tripit.product;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import com.tripit.region.Region;
import com.tripit.region.RegionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class ProductService {
    // 매물 조회와 저장
    private final ProductMapper productMapper;
    // 로그인 아이디로 회원 조회
    private final MemberMapper memberMapper;
    // 이용 장소의 지역 코드 확인
    private final RegionRegistry regionRegistry;
    private final ElectronicTicketMapper electronicTickets;

    private final ApplicationEventPublisher eventPublisher;

    // 홈에 보여줄 판매 가능 매물과 페이지 정보를 조회
    @Transactional(readOnly = true)
    public ProductPageResponse getProducts(String region, String type, String query, int page, int size) {
        String keyword = query == null || query.isBlank() ? null : query.strip();
        List<ProductSummaryResponse> items = productMapper.findAvailable(region, type, keyword, size, (long) page * size);
        long total = productMapper.countAvailable(region, type, keyword);
        long totalPages = total / size + (total % size == 0 ? 0 : 1);
        return new ProductPageResponse(items, page, size, total, totalPages);
    }

    // 등록과 수정에 공통으로 필요한 입력값을 검증한다.
    private void validateProductDetails(
            String title,
            Integer price,
            Integer capacity,
            OffsetDateTime usageStartAt,
            OffsetDateTime usageEndAt,
            OffsetDateTime saleEndsAt
    ) {
        if (title == null || title.isBlank() || title.strip().length() > 150) {
            throw new IllegalArgumentException("상품명은 1~150자로 입력해 주세요.");
        }

        if (price == null || price <= 0) {
            throw new IllegalArgumentException("판매가는 1원 이상이어야 합니다.");
        }

        if (capacity == null || capacity <= 0) {
            throw new IllegalArgumentException("이용 인원은 1명 이상이어야 합니다.");
        }

        if (usageStartAt == null || usageEndAt == null) {
            throw new IllegalArgumentException("이용 시작과 종료 시각을 입력해 주세요.");
        }

        if (!usageEndAt.isAfter(usageStartAt)) {
            throw new IllegalArgumentException("이용 종료 시각은 시작 시각보다 늦어야 합니다.");
        }

        if (saleEndsAt == null || !saleEndsAt.isAfter(OffsetDateTime.now())
                || saleEndsAt.isAfter(usageStartAt)) {
            throw new IllegalArgumentException(
                    "판매 마감은 현재 이후이며 이용 시작 시각을 넘을 수 없습니다."
            );
        }
    }

    // 이용 장소는 선택 입력이다. 입력했으면 지역과 좌표가 모두 있어야 한다.
    private void applyLocation(ProductCreateRequest request) {
        Region region = resolveLocation(request.getRegion(), request.getLatitude(), request.getLongitude());
        request.setRegionName(region == null ? null : region.name());
    }

    // 셋 다 없으면 null(장소 없음), 일부만 있거나 범위를 벗어나면 잘못된 요청이다
    private Region resolveLocation(String regionCode, Double latitude, Double longitude) {
        if (regionCode == null && latitude == null && longitude == null) {
            return null;
        }
        Region region = regionRegistry.find(regionCode).orElse(null);
        if (region == null || latitude == null || longitude == null
                || !(latitude >= 33 && latitude <= 39) || !(longitude >= 124 && longitude <= 132)) {
            throw new IllegalArgumentException("이용 장소를 다시 선택해 주세요.");
        }
        return region;
    }

    @Transactional
    public void createProduct(ProductCreateRequest request, String loginId) {
        createProduct(request, loginId, null);
    }

    @Transactional
    public void createProduct(ProductCreateRequest request, String loginId, ElectronicTicketMapper.TicketFile ticket) {
        OffsetDateTime saleEndsAt = request.getSaleEndsAt();
        validateProductDetails(
                request.getTitle(), request.getPrice(), request.getCapacity(),
                request.getUsageStartAt(), request.getUsageEndAt(), saleEndsAt
        );
        applyLocation(request);
        DeliveryMethod deliveryMethod = request.getDeliveryMethod();
        if (deliveryMethod == null) {
            deliveryMethod = ticket == null ? DeliveryMethod.MANUAL : DeliveryMethod.ELECTRONIC_AUTO;
        }
        if (deliveryMethod == DeliveryMethod.PDF_AUTO) {
            deliveryMethod = DeliveryMethod.ELECTRONIC_AUTO;
        }
        if ((deliveryMethod == DeliveryMethod.ELECTRONIC_AUTO) != (ticket != null)) {
            throw new IllegalArgumentException("전자티켓 자동 전달에만 티켓 파일을 첨부해야 합니다.");
        }
        request.setDeliveryMethod(deliveryMethod);

        long sellerId = lockActiveSellerId(loginId);

        var generated = new ProductMapper.GeneratedProductId();
        productMapper.insertProduct(
                request,
                toUtc(request.getUsageStartAt()),
                toUtc(request.getUsageEndAt()),
                toUtc(saleEndsAt),
                sellerId,
                generated
        );
        if (ticket != null) {
            electronicTickets.insert(generated.getId(), ticket.contents(), ticket.mediaType());
        }
        // 코스 알림이 이 매물로 완성되는 조건을 찾는다 (커밋 뒤 따로 실행)
        eventPublisher.publishEvent(new ProductRegisteredEvent(sellerId));
    }

    // 검증한 수정 값을 UTC로 변환해 본인의 판매 가능 매물에 저장한다.
    @Transactional
    public void updateMyProduct(long productId, String loginId, ProductUpdateRequest request) {
        String title = request.getTitle();
        OffsetDateTime usageStartAt = request.getUsageStartAt();
        OffsetDateTime usageEndAt = request.getUsageEndAt();
        OffsetDateTime saleEndsAt = request.getSaleEndsAt();
        validateProductDetails(
                title, request.getPrice(), request.getCapacity(),
                usageStartAt, usageEndAt, saleEndsAt
        );

        Region region = resolveLocation(request.getRegion(), request.getLatitude(), request.getLongitude());

        long sellerId = lockActiveSellerId(loginId);
        ProductUpdateData data = new ProductUpdateData(
                title.strip(), request.getPrice(), request.getOriginalPrice(), request.getCapacity(),
                toUtc(usageStartAt), toUtc(usageEndAt), toUtc(saleEndsAt),
                region == null ? null : region.code(), region == null ? null : region.name(),
                region == null ? null : request.getLatitude(), region == null ? null : request.getLongitude()
        );

        if (productMapper.updateActiveProduct(productId, sellerId, data) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "수정할 수 있는 매물을 찾을 수 없습니다.");
        }
    }

    // 탈퇴 처리와 같은 회원 행을 잠근 뒤 매물을 등록하거나 수정한다.
    private long lockActiveSellerId(String loginId) {
        Long sellerId = memberMapper.lockActiveTradingMemberId(loginId);
        if (sellerId == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "판매 가능한 회원 계정을 확인해 주세요.");
        }
        return sellerId;
    }

    // 로그인한 회원이 등록한 매물 목록을 조회
    @Transactional(readOnly = true)
    public List<MyProductSummaryResponse> getMyProducts(String loginId) {
        long sellerId = requireActiveSellerId(loginId);
        return productMapper.findBySellerId(sellerId);
    }

    @Transactional(readOnly = true)
    public long countMyActiveProducts(String loginId) {
        return productMapper.countActiveBySellerId(requireActiveSellerId(loginId));
    }

    // 활동하는 회원인 경우만 가능하도록 탈퇴한 경우 접근 불가
    private long requireActiveSellerId(String loginId) {
        MemberLoginInfo seller = memberMapper.findByLoginId(loginId);
        if (seller == null || !"ACTIVE".equals(seller.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "판매 가능한 회원 계정을 확인해 주세요.");
        }

        return seller.getId();
    }

    // 시간을 sql이랑맞추기
    private LocalDateTime toUtc(OffsetDateTime dateTime) {
        return dateTime.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    // 내 정보에서 올린 티켓을 상세 보기 하는 역할
    @Transactional(readOnly = true)
    public MyProductDetailResponse getMyProductDetail(long productId, String loginId) {
        long sellerId = requireActiveSellerId(loginId);

        MyProductDetailResponse listing =
                productMapper.findDetailByIdAndSellerId(productId, sellerId);

        if (listing == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "매물을 찾을 수 없습니다."
            );
        }

        return listing;
    }

    @Transactional(readOnly = true)
    public ProductDetailResponse getPublicProductDetail(long productId, String loginId) {
        ProductDetailResponse product = productMapper.findPublicDetailById(productId, loginId);

        if (product == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "판매 중인 상품을 찾을 수 없습니다."
            );
        }

        return product;
    }
}
