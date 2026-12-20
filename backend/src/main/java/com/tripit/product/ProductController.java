package com.tripit.product;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class ProductController {
    private static final Set<String> TYPES = Set.of("STAY", "EXPERIENCE", "TICKET");
    private static final int MAX_TICKET_BYTES = 5 * 1024 * 1024;
    private static final byte[] PDF_HEADER = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final Map<String, byte[]> TICKET_SIGNATURES = Map.of(
            MediaType.APPLICATION_PDF_VALUE, PDF_HEADER,
            MediaType.IMAGE_JPEG_VALUE, new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff},
            MediaType.IMAGE_PNG_VALUE, new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a}
    );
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

    @PostMapping(value = "/api/products", consumes = MediaType.APPLICATION_JSON_VALUE)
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

    @PostMapping(value = "/api/products", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public void createProductWithTicket(@RequestPart("product") ProductCreateRequest request,
                                        @RequestPart("ticket") MultipartFile ticket,
                                        Principal principal) throws IOException {
        if (ticket.getSize() > MAX_TICKET_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "티켓 파일은 최대 5MB까지 가능합니다.");
        }
        String mediaType = ticket.getContentType();
        byte[] signature = mediaType == null ? null : TICKET_SIGNATURES.get(mediaType);
        byte[] contents = ticket.getBytes();
        if (signature == null || contents.length <= signature.length
                || !Arrays.equals(contents, 0, signature.length, signature, 0, signature.length)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "전자티켓은 PDF, JPG, PNG로 첨부해 주세요.");
        }
        try {
            productService.createProduct(request, principal.getName(), new ElectronicTicketMapper.TicketFile(contents, mediaType));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage(), exception);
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