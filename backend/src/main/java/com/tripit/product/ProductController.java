package com.tripit.product;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class ProductController {
    private static final Set<String> TYPES = Set.of("STAY", "EXPERIENCE", "TICKET");
    private final ProductService productService;

    @GetMapping("/api/products")
    public ProductPageResponse getProducts(
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String type,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        if (page < 0 || size < 1 || size > 50) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "페이지 범위가 올바르지 않습니다."
            );
        }

        if (type != null && !TYPES.contains(type)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "지원하지 않는 매물 유형입니다."
            );
        }

        return productService.getProducts(region, type, query, page, size);
    }

    // 구매자용 공개 상품 상세
    @GetMapping("/api/products/{productId}")
    public ProductDetailResponse getPublicProductDetail(
            @PathVariable("productId") long productId, Principal principal
    ) {
        return productService.getPublicProductDetail(productId, principal == null ? null : principal.getName());
    }

    @PostMapping("/api/products")
    @ResponseStatus(HttpStatus.CREATED)
    public void createProduct(
            @RequestBody ProductCreateRequest request,
            Principal principal
    ) {
        try {
            productService.createProduct(request, principal.getName());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, exception.getMessage(), exception
            );
        }
    }

    @GetMapping("/api/me/products")
    public List<MyProductSummaryResponse> getMyProducts(Principal principal) {
        return productService.getMyProducts(principal.getName());
    }

    @GetMapping("/api/me/products/active-count")
    public Map<String, Long> countMyActiveProducts(Principal principal) {
        return Map.of("activeListingCount", productService.countMyActiveProducts(principal.getName()));
    }

    @GetMapping("/api/me/products/{productId}")
    public MyProductDetailResponse getMyProductDetail(
            @PathVariable("productId") long productId,
            Principal principal
    ) {
        return productService.getMyProductDetail(productId, principal.getName());
    }

    @PatchMapping("/api/me/products/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateMyProduct(
            @PathVariable("productId") long productId,
            @RequestBody ProductUpdateRequest request,
            Principal principal
    ) {
        try {
            productService.updateMyProduct(productId, principal.getName(), request);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, exception.getMessage(), exception
            );
        }
    }
}