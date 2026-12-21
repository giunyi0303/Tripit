package com.tripit.course.alert;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

/** 회원이 저장한 "이 조건으로 코스가 생기면 알려줘". conditionsJson은 추천 요청 본문(RecommendRequest) 그대로다. */
@Getter
@Setter
public class CourseAlert {
    private Long id;
    private long memberId;
    private String conditionsJson;
    private String region;
    private String summary;
    private LocalDate expiresOn;
    private boolean active;
    private LocalDateTime createdAt;
    private int hitCount;
    private LocalDateTime lastHitAt;
}
