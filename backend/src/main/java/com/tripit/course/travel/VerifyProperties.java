package com.tripit.course.travel;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 이동시간 검증 설정 (노션 4장, 11장).
 *
 * @param maxVerifiedCourses 요청 1건에서 검증할 코스 수 상한. 검증에서 떨어진 코스를 다음 후보로 바꾸다 보면 늘어나므로 묶어 둔다
 * @param deadline 이동시간 검증 전체 시간 예산 (노션 11장: 1초)
 */
@ConfigurationProperties("tripit.course.verify")
public record VerifyProperties(int maxVerifiedCourses, Duration deadline) {

    public VerifyProperties {
        maxVerifiedCourses = maxVerifiedCourses <= 0 ? 9 : maxVerifiedCourses;
        deadline = deadline == null ? Duration.ofSeconds(1) : deadline;
    }

    public static VerifyProperties defaults() {
        return new VerifyProperties(9, Duration.ofSeconds(1));
    }
}
