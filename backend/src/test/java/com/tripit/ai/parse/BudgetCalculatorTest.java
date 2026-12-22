package com.tripit.ai.parse;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BudgetCalculatorTest {

    @Test
    void 기준에_맞는_값만_곱한다() {
        assertThat(BudgetCalculator.total(200_000, false, false, 3, 2)).isEqualTo(200_000);
        assertThat(BudgetCalculator.total(200_000, true, false, 3, 2)).isEqualTo(600_000);
        assertThat(BudgetCalculator.total(200_000, false, true, 3, 2)).isEqualTo(400_000);
        assertThat(BudgetCalculator.total(200_000, true, true, 3, 2)).isEqualTo(1_200_000);
    }

    @Test
    void 계산에_필요한_값이_없으면_null이다() {
        assertThat(BudgetCalculator.total(100_000, true, false, null, 2)).isNull();
        assertThat(BudgetCalculator.total(100_000, false, true, 2, null)).isNull();
        assertThat(BudgetCalculator.total(100_000, false, true, 2, 0)).isNull();
        assertThat(BudgetCalculator.total(100_000, false, false, null, null)).isEqualTo(100_000);
    }

    @Test
    void 범위를_벗어나면_null이다() {
        assertThat(BudgetCalculator.total(0, false, false, 1, 1)).isNull();
        assertThat(BudgetCalculator.total(2_000_000_000, true, false, 2, 1)).isNull();
    }
}
