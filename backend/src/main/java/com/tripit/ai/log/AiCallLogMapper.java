package com.tripit.ai.log;

import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AiCallLogMapper {

    void insert(AiCallLog log);
}
