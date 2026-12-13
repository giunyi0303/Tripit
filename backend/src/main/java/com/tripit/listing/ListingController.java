package com.tripit.listing;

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
public class ListingController {
    private static final Set<String> TYPES = Set.of("STAY", "EXPERIENCE", "TICKET");
    private final ListingService listingService;

    @GetMapping("/api/listings")
    public ListingPageResponse getListings(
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
        return listingService.getListings(region, type, page, size);
    }

    @PostMapping("/api/listings")
    @ResponseStatus(HttpStatus.CREATED)
    public void createListing(
            @RequestBody ListingCreateRequest request,
            Principal principal
    ) {
        try {
            listingService.createListing(request, principal.getName());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, exception.getMessage(), exception
            );
        }
    }

    @GetMapping("/api/me/listings")
    public List<MyListingSummaryResponse> getMyListings(Principal principal) {
        return listingService.getMyListings(principal.getName());
    }

    @GetMapping("/api/me/listings/active-count")
    public Map<String, Long> countMyActiveListings(Principal principal) {
        return Map.of("activeListingCount", listingService.countMyActiveListings(principal.getName()));
    }

    @GetMapping("/api/me/listings/{listingId}")
    public MyListingDetailResponse getMyListingDetail(
            @PathVariable("listingId") long listingId,
            Principal principal
    ) {
        return listingService.getMyListingDetail(listingId, principal.getName());
    }
    @PatchMapping("/api/me/listings/{listingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateMyListing(
            @PathVariable("listingId") long listingId,
            @RequestBody ListingUpdateRequest request,
            Principal principal
    ) {
        try {
            listingService.updateMyListing(listingId, principal.getName(), request);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, exception.getMessage(), exception
            );
        }
    }
}
