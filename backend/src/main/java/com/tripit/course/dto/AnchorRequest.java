package com.tripit.course.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 매물 하나를 중심으로 코스를 만들기 전에 그 매물을 확인하는 요청. */
public record AnchorRequest(@NotNull @Positive Long productId) {
}
