package com.tripit.course.edit;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;

/**
 * 추천 코스를 말로 고치는 요청. 예: "2번 코스에서 숙소만 더 싼 걸로"
 *
 * @param rank 화면에서 보고 있는 코스. 문장에 "2번 코스"가 없으면 이 코스를 고친다
 * @param excludedProductIds 이미 보여준 매물. 다시 나오지 않게 한다
 */
public record CourseEditRequest(@NotBlank String requestId, @NotNull Integer rank, @NotBlank @Size(max = 200) String sentence,
                                @Size(max = 100) List<@NotNull Long> excludedProductIds) {

    public Set<Long> excluded() {
        return excludedProductIds == null ? Set.of() : Set.copyOf(excludedProductIds);
    }
}
