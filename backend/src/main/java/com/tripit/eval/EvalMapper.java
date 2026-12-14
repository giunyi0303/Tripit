package com.tripit.eval;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** eval_cases, eval_results 저장. */
@Mapper
public interface EvalMapper {

    int insertCaseIfAbsent(@Param("sentence") String sentence, @Param("expectedJson") String expectedJson,
                           @Param("ambiguous") boolean ambiguous, @Param("source") String source);

    /** 한 번의 실행은 createdAt이 모두 같다. */
    int insertResult(@Param("sentence") String sentence, @Param("expectedJson") String expectedJson,
                     @Param("promptVersion") String promptVersion, @Param("actualJson") String actualJson,
                     @Param("correctFields") int correctFields, @Param("totalFields") int totalFields,
                     @Param("createdAt") LocalDateTime createdAt);

    List<String> findRegionsOnSale(@Param("now") LocalDateTime now);
}
