package com.tripit.course;

import com.tripit.course.engine.EngineStats;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 추천 한 번의 탐색 과정. 개발자 화면의 "탐색 과정 보기"와 발표용이고, 추천 결과에는 영향이 없다.
 *
 * @param onSaleProducts 위치가 있어 추천에 쓸 수 있는 판매 중 매물 수 (조건을 걸기 전)
 * @param steps 처음 조건과, 코스가 없어 조건을 넓힐 때마다의 탐색
 * @param keptCourses 엔진이 여행마다 점수 상위로 남긴 코스 후보 수
 * @param verifyRejected 이동시간 검증에서 빠진 코스 수
 * @param selected 최종으로 보여준 코스 수
 */
public record SearchReport(String requestId, LocalDateTime createdAt, boolean cacheHit, boolean random,
                           int onSaleProducts, List<Step> steps, int keptCourses, int verifyRejected, int selected,
                           long verifyMs, long totalMs) {

    /**
     * @param relaxation 넓힌 조건(`Relaxation` 이름). 처음 조건이면 null
     * @param candidates 조건에 맞아 읽은 후보 매물 수 (지역을 합친 수)
     * @param trips 엔진을 돌린 여행 수 (지역 × 출발일)
     * @param courses 이 단계에서 나온 코스 후보 수
     */
    public record Step(String relaxation, List<String> regions, int candidates, int trips, EngineStats engine,
                       int courses, long filterMs, long engineMs) {
    }
}
