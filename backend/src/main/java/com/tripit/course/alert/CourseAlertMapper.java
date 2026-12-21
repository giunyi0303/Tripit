package com.tripit.course.alert;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CourseAlertMapper {

    void insertAlert(CourseAlert alert);

    List<CourseAlert> findByMember(@Param("memberId") long memberId);

    CourseAlert findByIdAndMember(@Param("id") long id, @Param("memberId") long memberId);

    CourseAlert findActiveSame(@Param("memberId") long memberId, @Param("conditionsJson") String conditionsJson,
                               @Param("today") LocalDate today);

    int countActive(@Param("memberId") long memberId, @Param("today") LocalDate today);

    int deleteByIdAndMember(@Param("id") long id, @Param("memberId") long memberId);

    Long findMaxProductId();

    List<NewProduct> findProductsAfter(@Param("afterId") long afterId);

    /** 새 매물과 지역이 맞고(조건에 지역이 없으면 모두) 매물 주인이 아닌 회원의 기다리는 조건 */
    List<CourseAlert> findWaiting(@Param("region") String region, @Param("sellerId") Long sellerId,
                                  @Param("today") LocalDate today);

    void insertNotification(Map<String, Object> notification);

    void insertHit(@Param("alertId") long alertId, @Param("productId") long productId,
                   @Param("notificationId") long notificationId, @Param("checkMs") int checkMs,
                   @Param("createdAt") LocalDateTime createdAt);

    void insertRun(@Param("productId") long productId, @Param("alertsChecked") int alertsChecked,
                   @Param("matched") int matched, @Param("elapsedMs") int elapsedMs,
                   @Param("createdAt") LocalDateTime createdAt);

    Map<String, Object> runStats(@Param("from") LocalDateTime from);

    Map<String, Object> notificationStats(@Param("from") LocalDateTime from);

    int countAllActive(@Param("today") LocalDate today);
}
