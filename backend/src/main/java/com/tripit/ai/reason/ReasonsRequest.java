package com.tripit.ai.reason;

import jakarta.validation.constraints.NotBlank;

/**
 * @param requestId recommend 응답의 requestId
 */
public record ReasonsRequest(@NotBlank String requestId) {
}
