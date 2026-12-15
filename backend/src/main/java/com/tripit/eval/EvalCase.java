package com.tripit.eval;

import com.tripit.condition.CourseConditions;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.springframework.core.io.Resource;
import tools.jackson.databind.ObjectMapper;

/**
 * 평가 문장과 정답 조건.
 *
 * @param baseDate "내일" 같은 상대 날짜의 기준일. 고정해야 정답이 바뀌지 않는다
 * @param ambiguous 필수 조건이 빠져 다시 물어봐야 하는 문장인지
 * @param previous 이어서 고치는 문장이면 그 이전 조건. 새 문장이면 null
 * @param source 문장을 어디서 얻었는지. 출처별로 정확도를 나눠 본다
 */
public record EvalCase(String sentence, LocalDate baseDate, boolean ambiguous, String source, CourseConditions expected,
                       CourseConditions previous) {

    /** 한 줄에 문장 하나인 JSON Lines 파일을 읽는다. */
    public static List<EvalCase> load(Resource file, ObjectMapper objectMapper) {
        try {
            return file.getContentAsString(StandardCharsets.UTF_8).lines()
                    .filter(line -> !line.isBlank())
                    .map(line -> objectMapper.readValue(line, EvalCase.class))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
