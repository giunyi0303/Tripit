package com.tripit.ai.reason;

import java.text.NumberFormat;
import java.util.Locale;

/**
 * LLM이 실패하거나 사실 대조에 걸렸을 때 쓰는 템플릿 문장 (노션 12장).
 * 코스 데이터만으로 만들어서 사실 대조를 항상 통과한다.
 */
public final class ReasonTemplate {

    private ReasonTemplate() {
    }

    public static String render(CourseFacts f) {
        String length = f.nights() == 0 ? "당일" : f.nights() + "박 " + f.days() + "일";
        // 원가를 적지 않은 매물만 있으면 할인율이 0이다
        String discount = f.discountPercent() > 0 ? "원가 대비 " + f.discountPercent() + "% 저렴한 " : "";
        String first = discount + f.region() + " " + length + " 코스예요.";
        StringBuilder names = new StringBuilder();
        int shown = Math.min(2, f.items().size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                names.append(", ");
            }
            names.append('「').append(f.items().get(i).title()).append('」');
        }
        String second = f.items().size() > shown
                ? names + " 등 상품 " + f.items().size() + "개가 모두 " + won(f.totalPrice()) + "이에요."
                : names + "까지 모두 " + won(f.totalPrice()) + "이에요.";
        return first + " " + second;
    }

    static String won(int amount) {
        return NumberFormat.getNumberInstance(Locale.KOREA).format(amount) + "원";
    }
}
