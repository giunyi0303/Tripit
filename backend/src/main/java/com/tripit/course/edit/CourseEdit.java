package com.tripit.course.edit;

import com.tripit.condition.ProductType;
import java.util.List;

/**
 * 문장에서 읽은 고칠 내용.
 *
 * @param rank 문장에서 말한 코스. 말하지 않았으면 null
 * @param target 바꿀 매물의 유형. 말하지 않았으면 null
 * @param cheaper 지금 매물보다 싼 것으로
 * @param wanted 바꿀 매물에 있어야 하는 태그 ("실내로", "바다 보이는 곳으로")
 * @param unwanted 바꿀 매물에 없어야 하는 태그 ("바다 말고")
 */
public record CourseEdit(Integer rank, ProductType target, boolean cheaper, List<String> wanted, List<String> unwanted) {

    /** 무엇을 바꾸라는지 하나라도 알아들었는지 */
    public boolean understood() {
        return target != null || cheaper || !wanted.isEmpty() || !unwanted.isEmpty();
    }
}
