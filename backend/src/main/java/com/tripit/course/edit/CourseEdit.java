package com.tripit.course.edit;

import com.tripit.condition.ProductType;
import java.util.List;

/**
 * 문장에서 읽은 고칠 내용.
 *
 * @param rank 문장에서 말한 코스. 말하지 않았으면 null
 * @param target 바꿀(뺄, 더할) 매물의 유형. 말하지 않았으면 null
 * @param cheaper 지금 매물보다 싼 것으로
 * @param wanted 새 매물에 있어야 하는 태그 ("실내로", "바다 보이는 곳으로", "요트로")
 * @param unwanted 바꿀(뺄) 매물을 고르는 태그이자 새 매물에 없어야 하는 태그 ("바다 말고", "서핑은 싫어")
 * @param action 무엇을 할지
 * @param locked 마음에 든다고 한 매물 유형. 고르지 않는다 ("숙소는 마음에 드는데")
 * @param travelStyle 바꿀 여행 스타일. action이 STYLE일 때만
 */
public record CourseEdit(Integer rank, ProductType target, boolean cheaper, List<String> wanted, List<String> unwanted,
                         Action action, List<ProductType> locked, String travelStyle) {

    public enum Action {
        /** 매물 하나를 다른 것으로 */
        REPLACE,
        /** 매물 하나를 뺀다 */
        REMOVE,
        /** 남은 시간과 예산으로 매물 하나를 더한다 */
        ADD,
        /** 이동이 가장 먼 낮 일정을 더 가까운 것으로 */
        CLOSER,
        /** 여행 스타일을 바꿔 다시 찾는다 */
        STYLE
    }

    public CourseEdit(Integer rank, ProductType target, boolean cheaper, List<String> wanted, List<String> unwanted) {
        this(rank, target, cheaper, wanted, unwanted, Action.REPLACE, List.of(), null);
    }

    /** 무엇을 바꾸라는지 하나라도 알아들었는지 */
    public boolean understood() {
        return action != Action.REPLACE || target != null || cheaper || !wanted.isEmpty() || !unwanted.isEmpty();
    }
}
