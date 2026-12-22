package com.tripit.member;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PublicMemberMapper {
    Profile findProfile(@Param("memberId") long memberId);
    record Profile(String id, String nickname, long completedSales, int joinedYear, int joinedMonth, long tradeScore) {
        public int getClipCount() {
            if (tradeScore >= 30) return 3;
            if (tradeScore >= 10) return 2;
            if (tradeScore >= 3) return 1;
            return 0;
        }
    }
}
