package com.tripit.ai.stats;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface LlmStatsMapper {

    /** from 이후(UTC) 호출 기록. from이 null이면 전체. includeMock이 false면 모의 LLM 기록은 뺀다. */
    List<LlmCallRow> findCalls(@Param("from") LocalDateTime from, @Param("includeMock") boolean includeMock);
}
