package com.tripit.product;

/** 매물을 새로 등록했다. 코스 알림이 이 이벤트를 받아 기다리던 조건과 맞춰 본다. */
public record ProductRegisteredEvent(long sellerId) {
}
