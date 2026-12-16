package com.contentops.job.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** 단가는 계산 검증용 임의 값이다(실제 Gemini 가격이 아니다). */
@DisplayName("비용 계산 (토큰 × 100만 토큰당 단가)")
class CostCalculatorTest {

    @Test
    @DisplayName("입력 1,000 + 출력 500 토큰, 단가 1.00 / 4.00 USD → 0.003000")
    void 비용_계산() {
        LlmProperties.Price price = new LlmProperties.Price(new BigDecimal("1.00"), new BigDecimal("4.00"));

        BigDecimal cost = CostCalculator.calculate(price, 1_000, 500);

        // 1000 × 1.00 / 1e6 + 500 × 4.00 / 1e6 = 0.001 + 0.002
        assertThat(cost).isEqualByComparingTo("0.003000");
        assertThat(cost.scale()).isEqualTo(6);
    }

    @Test
    @DisplayName("단가가 0 이면(미설정) 비용 0")
    void 단가_미설정() {
        LlmProperties.Price price = new LlmProperties.Price(BigDecimal.ZERO, BigDecimal.ZERO);

        assertThat(CostCalculator.calculate(price, 1_000, 500)).isEqualByComparingTo("0");
    }
}
