package com.contentops.job.llm;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 토큰 수 × 단가. 돈 계산이라 double 대신 BigDecimal, DB 컬럼(numeric(12,6))과 같은 소수 6자리로 맞춘다. */
@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(LlmProperties.class)
public class CostCalculator {

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);

    private final LlmProperties properties;

    public BigDecimal costUsd(int promptTokens, int completionTokens) {
        return calculate(properties.price(), promptTokens, completionTokens);
    }

    static BigDecimal calculate(LlmProperties.Price price, int promptTokens, int completionTokens) {
        BigDecimal input = price.inputPerMillionTokens().multiply(BigDecimal.valueOf(promptTokens));
        BigDecimal output = price.outputPerMillionTokens().multiply(BigDecimal.valueOf(completionTokens));
        return input.add(output).divide(MILLION, 6, RoundingMode.HALF_UP);
    }
}
