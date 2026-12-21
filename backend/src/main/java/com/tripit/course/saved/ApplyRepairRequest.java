package com.tripit.course.saved;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 대체 코스 중 하나를 저장 코스에 적용하는 요청. */
public record ApplyRepairRequest(@NotBlank String requestId, @NotNull @Min(1) Integer rank) {
}
