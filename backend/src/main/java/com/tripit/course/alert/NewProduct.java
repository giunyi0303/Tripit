package com.tripit.course.alert;

/** 코스 알림을 확인할 새 매물. region이 없으면 코스에 들어갈 수 없다. */
public record NewProduct(long id, String title, String region, Long sellerId) {
}
