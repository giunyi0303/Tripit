package com.tripit.course.engine;

/** 조합 엔진이 매물을 코스에 넣지 못한 이유. 넣지 못하면 그 아래 조합은 모두 건너뛴다. */
public enum PruneReason {
    BUDGET("예산 초과"),
    SAME_NIGHT("같은 밤에 숙박 2개"),
    DAILY_LIMIT("하루 체험 수 초과"),
    TIME_OVERLAP("시간 겹침"),
    TRAVEL_GAP("체험 사이 이동시간 부족"),
    TOO_FAR("하루 이동거리 초과");

    private final String label;

    PruneReason(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
