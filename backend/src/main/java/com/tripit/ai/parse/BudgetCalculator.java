package com.tripit.ai.parse;

/** 말한 금액과 기준(1인당, 1박당)으로 총예산을 계산한다. 규칙 파서와 LLM 답(parse_v5부터)이 함께 쓴다. */
final class BudgetCalculator {

    private BudgetCalculator() {
    }

    /**
     * @param people 총 인원. 1인당 금액인데 모르면 총예산도 알 수 없다
     * @param nights 숙박 일수. 1박당 금액인데 모르거나 당일이면 총예산도 알 수 없다
     * @return 총예산(원). 계산할 수 없거나 범위를 벗어나면 null
     */
    static Integer total(long amount, boolean perPerson, boolean perNight, Integer people, Integer nights) {
        if ((perPerson && people == null) || (perNight && (nights == null || nights <= 0))) {
            return null;
        }
        long total = amount * (perPerson ? people : 1) * (perNight ? nights : 1);
        return total > 0 && total <= Integer.MAX_VALUE ? (int) total : null;
    }
}
