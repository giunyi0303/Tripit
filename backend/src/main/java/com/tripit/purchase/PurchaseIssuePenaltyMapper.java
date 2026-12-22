package com.tripit.purchase;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PurchaseIssuePenaltyMapper {
    void record(@Param("requestId") long requestId);
    Penalty find(@Param("requestId") long requestId);
    int reverse(@Param("requestId") long requestId, @Param("reason") String reason, @Param("loginId") String loginId);
    record Penalty(int points, String reversedReason) {}
}
