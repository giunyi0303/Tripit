package com.tripit.ai.reason;

import java.util.List;

public record ReasonsResponse(String requestId, String promptVersion, List<CourseReason> reasons) {
}
