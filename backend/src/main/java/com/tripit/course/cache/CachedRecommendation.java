package com.tripit.course.cache;

import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.CourseItemDto;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 같은 조건으로 다시 들어온 추천 요청에 그대로 돌려줄 결과. requestId는 요청마다 새로 붙인다.
 */
public record CachedRecommendation(List<CourseDto> courses, List<String> relaxed, String nextAction) {

    /** 매물 id → 추천할 때의 version. 다시 꺼낼 때 매물이 그대로인지 비교한다. */
    public Map<Long, Integer> productVersions() {
        return courses.stream()
                .flatMap(c -> c.items().stream())
                .collect(Collectors.toUnmodifiableMap(CourseItemDto::productId, CourseItemDto::version, (a, b) -> a));
    }
}
