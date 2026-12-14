package com.tripit.course.dto;

import com.tripit.condition.CourseConditions;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param previousConditions 이어서 고칠 조건. 이번 문장에서 말한 필드만 바뀐다. 처음 입력이면 생략한다
 */
public record ParseRequest(@NotBlank @Size(max = 500) String sentence, CourseConditions previousConditions) {
}
