package com.tripit.course.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;

/**
 * 추천 코스에서 매물 하나를 바꾸는 요청.
 *
 * @param productId 바꿀 매물
 * @param excludedProductIds 이미 보여준 매물. 다시 나오지 않게 한다
 */
public record ReplaceItemRequest(@NotBlank String requestId, @NotNull Integer rank, @NotNull Long productId,
                                 @Size(max = 100) List<@NotNull Long> excludedProductIds) {

    public Set<Long> excluded() {
        return excludedProductIds == null ? Set.of() : Set.copyOf(excludedProductIds);
    }
}
