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

    @GetMapping("/api/listings")
    public ProductPageResponse getProducts(
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        if (page < 0 || size < 1 || size > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "페이지 범위가 올바르지 않습니다.");
        }
        if (type != null && !TYPES.contains(type)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지원하지 않는 매물 유형입니다.");
        }
        return productService.getProducts(region, type, page, size);
    }

    @PostMapping("/api/listings")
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

    @GetMapping("/api/me/listings")
    public List<MyProductSummaryResponse> getMyProducts(Principal principal) {
        return productService.getMyProducts(principal.getName());
    }

    @GetMapping("/api/me/listings/active-count")
    public Map<String, Long> countMyActiveProducts(Principal principal) {
        return Map.of("activeListingCount", productService.countMyActiveProducts(principal.getName()));
    }

    @GetMapping("/api/me/listings/{listingId}")
    public MyProductDetailResponse getMyProductDetail(
            @PathVariable("listingId") long productId,
            Principal principal
    ) {
        return productService.getMyProductDetail(productId, principal.getName());
    }
    @PatchMapping("/api/me/listings/{listingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateMyProduct(
            @PathVariable("listingId") long productId,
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
