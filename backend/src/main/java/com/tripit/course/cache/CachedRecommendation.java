package com.tripit.course.cache;

import com.tripit.course.dto.CourseDto;
import com.tripit.course.dto.CourseItemDto;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 같은 조건으로 다시 들어온 추천 요청에 그대로 돌려줄 결과. requestId는 요청마다 새로 붙인다.
 */
public record CachedRecommendation(List<CourseDto> courses, List<String> relaxed, String nextAction) {

    public Set<Long> productIds() {
        return courses.stream()
                .flatMap(c -> c.items().stream())
                .map(CourseItemDto::productId)
                .collect(Collectors.toUnmodifiableSet());
    }
}
