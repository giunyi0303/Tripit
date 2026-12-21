package com.tripit.course;

import com.tripit.course.product.CandidateQuery;
import com.tripit.course.product.Product;
import com.tripit.course.tag.ProductTagService;
import com.tripit.course.product.CourseProductMapper;
import com.tripit.course.product.ProductStatus;
import com.tripit.course.product.RegionCandidateStat;
import com.tripit.region.RegionRegistry;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * 후보 필터 (노션 3장). SQL로 먼저 줄이고 지역당 최대 candidate-limit개로 자른다.
 */
@Component
public class CandidateFilter {

    private static final int OPEN_DATE_LIMIT = 500;

    private final CourseProductMapper productMapper;
    private final RegionRegistry regionRegistry;
    private final CourseProperties props;
    private final Clock clock;
    private final ProductTagService productTags;

    public CandidateFilter(CourseProductMapper productMapper, RegionRegistry regionRegistry, CourseProperties props,
                           Clock clock, ProductTagService productTags) {
        this.productTags = productTags;
        this.productMapper = productMapper;
        this.regionRegistry = regionRegistry;
        this.props = props;
        this.clock = clock;
    }

    /**
     * 탐색할 지역 목록. 코스 하나는 한 지역 안에서만 만든다.
     * 지역이 "어디든"(null)이면 후보 수와 평균 할인율 상위 N개 지역만 탐색한다 (노션 10장).
     */
    public List<String> searchRegions(SearchSpec spec) {
        if (spec.region() != null) {
            List<String> regions = new ArrayList<>();
            regions.add(spec.region());
            if (spec.includeNeighbors()) {
                regions.addAll(regionRegistry.neighbors(spec.region()));
            }
            return regions;
        }
        return productMapper.findTopRegions(query(spec, null, props.anyRegionTopN())).stream()
                .map(RegionCandidateStat::getRegionCode)
                .toList();
    }

    /** 조건에 맞는 매물이 있는 지역 중 무작위 N개. 아무 조건도 없을 때 쓴다. */
    public List<String> randomRegions(SearchSpec spec) {
        List<String> regions = productMapper.findTopRegions(query(spec, null, Integer.MAX_VALUE)).stream()
                .map(RegionCandidateStat::getRegionCode)
                .collect(Collectors.toCollection(ArrayList::new));
        Collections.shuffle(regions);
        return List.copyOf(regions.subList(0, Math.min(regions.size(), props.anyRegionTopN())));
    }

    /** 할인율 순 후보. 날짜를 정하지 않았으면 여러 날짜의 매물이 섞이므로 더 많이 읽는다. */
    public List<Product> findCandidates(SearchSpec spec, String regionCode) {
        return find(spec, regionCode, spec.hasOpenDates() ? OPEN_DATE_LIMIT : props.candidateLimit());
    }

    /**
     * 후보 개수 제한 없이 읽어 조건에 맞는 것만 할인율 순으로 max개. 꼭 할 활동의 매물이 할인율이 낮아
     * {@link #findCandidates}의 제한에 잘렸을 때 채워 넣는다.
     */
    public List<Product> findMatching(SearchSpec spec, String regionCode, java.util.function.Predicate<Product> wanted, int max) {
        return find(spec, regionCode, Integer.MAX_VALUE).stream().filter(wanted).limit(max).toList();
    }

    private List<Product> find(SearchSpec spec, String regionCode, int limit) {
        List<Product> candidates = productMapper.findCandidates(query(spec, regionCode, limit));
        // DB는 UTC, 조합 엔진은 여행지 현지(한국) 시간으로 계산한다
        for (Product p : candidates) {
            p.setStartAt(toLocal(p.getStartAt()));
            p.setEndAt(toLocal(p.getEndAt()));
        }
        productTags.fill(candidates);
        return candidates;
    }

    /** 추천에 쓸 수 있는(판매 중, 위치 있음) 매물을 id로. excludedSellerId가 올린 매물은 뺀다. */
    public List<Product> findSellable(java.util.Collection<Long> ids, Long excludedSellerId) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Product> found = productMapper.findSellable(ids, ProductStatus.ON_SALE, nowUtc(), excludedSellerId);
        for (Product p : found) {
            p.setStartAt(toLocal(p.getStartAt()));
            p.setEndAt(toLocal(p.getEndAt()));
        }
        productTags.fill(found);
        return found;
    }

    /** 조건을 걸기 전, 위치가 있어 추천에 쓸 수 있는 판매 중 매물 수 (탐색 과정 보기용). */
    public int countOnSale() {
        return productMapper.countOnSale(ProductStatus.ON_SALE, nowUtc());
    }

    /** 추천할 때의 매물이 모두 판매 중이고 version도 그대로인지 확인한다. */
    public boolean isCurrent(Map<Long, Integer> versions) {
        if (versions.isEmpty()) {
            return true;
        }
        List<Product> sellable = productMapper.findSellableVersions(versions.keySet(), ProductStatus.ON_SALE, nowUtc());
        return sellable.size() == versions.size()
                && sellable.stream().allMatch(p -> versions.get(p.getId()) == p.getVersion());
    }

    /** 추천에서 뺄 매물이 있는 회원인지. 대부분은 없어서 같은 조건의 추천을 함께 캐시할 수 있다. */
    public boolean isSelling(long memberId) {
        return productMapper.countSellable(memberId, ProductStatus.ON_SALE, nowUtc()) > 0;
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }

    private CandidateQuery query(SearchSpec spec, String regionCode, int limit) {
        return CandidateQuery.builder()
                .status(ProductStatus.ON_SALE)
                .regionCode(regionCode)
                .from(toUtc(spec.windowFrom()))
                .to(toUtc(spec.windowTo()))
                .now(nowUtc())
                .people(spec.people())
                .maxPrice(spec.budget())
                .types(spec.productTypes())
                .limit(limit)
                .excludedSellerId(spec.excludedSellerId())
                .build();
    }

    private LocalDateTime toUtc(LocalDateTime local) {
        return local.atZone(clock.getZone()).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private LocalDateTime toLocal(LocalDateTime utc) {
        return utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(clock.getZone()).toLocalDateTime();
    }
}
