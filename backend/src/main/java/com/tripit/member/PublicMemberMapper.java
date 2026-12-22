package com.tripit.member;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PublicMemberMapper {
    Profile findProfile(@Param("memberId") long memberId);
    record Profile(String id, String nickname, long completedSales, int joinedYear, int joinedMonth) {}
}
