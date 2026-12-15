package com.tripit.course.alert;

/**
 * 코스 알림 지표.
 *
 * @param activeAlerts 지금 기다리는 조건 수
 * @param productsChecked 확인한 새 매물 수
 * @param alertsChecked 매물마다 맞춰 본 조건 수의 합
 * @param avgCheckMs 조건 하나를 확인하는 데 걸린 평균 시간. 확인한 조건이 없으면 null
 * @param notificationsSent 보낸 알림 수
 * @param notificationsOpened 알림을 눌러 본 수
 * @param openRate notificationsOpened / notificationsSent. 보낸 알림이 없으면 null
 */
public record CourseAlertStats(int activeAlerts, int productsChecked, int alertsChecked, Double avgCheckMs,
                               int notificationsSent, int notificationsOpened, Double openRate) {
}
