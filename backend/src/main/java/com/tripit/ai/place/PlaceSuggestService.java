package com.tripit.ai.place;

import com.tripit.external.location.KakaoLocalClient;
import com.tripit.external.location.Location;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * 판매하기에서 상품명만 보고 이용 장소를 미리 찾아 준다. 판매자가 화면에서 맞는지 보고 고칠 수 있다.
 * 1) 상품명 그대로, 수량·상품 종류 단어를 뺀 상품명으로 장소 검색 → 2) 그래도 없으면 LLM이 뽑은 검색어로 검색.
 */
@Service
public class PlaceSuggestService {

    private static final Pattern QUANTITY = Pattern.compile("\\d+(박|일|인|명|매|회|시간)?");
    private static final Pattern TICKET_WORD = Pattern.compile(".*(입장권|이용권|체험권|숙박권|티켓)");

    private final KakaoLocalClient locations;
    private final PlaceQueryExtractor extractor;

    public PlaceSuggestService(KakaoLocalClient locations, PlaceQueryExtractor extractor) {
        this.locations = locations;
        this.extractor = extractor;
    }

    /** @param source TITLE(상품명으로 바로 찾음) 또는 AI(LLM이 뽑은 검색어로 찾음) */
    public record Suggestion(Location location, String source, String query) {
    }

    /** @throws com.tripit.external.ExternalApiException 장소 검색 API를 부르지 못한 경우 */
    public Optional<Suggestion> suggest(String title, Long memberId) {
        String trimmed = title.strip();
        Set<String> tried = new LinkedHashSet<>(List.of(trimmed, withoutCounts(trimmed)));
        tried.removeIf(String::isBlank);
        for (String query : tried) {
            Optional<Suggestion> found = first(query, "TITLE");
            if (found.isPresent()) {
                return found;
            }
        }
        return extractor.extract(trimmed, memberId)
                .filter(query -> !tried.contains(query))
                .flatMap(query -> first(query, "AI"));
    }

    private Optional<Suggestion> first(String query, String source) {
        return locations.search(query).stream().findFirst().map(location -> new Suggestion(location, source, query));
    }

    /** "강릉 바다 전망 호텔 1박" → "강릉 바다 전망 호텔" */
    static String withoutCounts(String title) {
        return Arrays.stream(title.split("\\s+"))
                .filter(word -> !QUANTITY.matcher(word).matches() && !TICKET_WORD.matcher(word).matches())
                .collect(Collectors.joining(" "));
    }
}
