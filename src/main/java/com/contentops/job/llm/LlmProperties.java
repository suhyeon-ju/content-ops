package com.contentops.job.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;

/**
 * app.llm.* (CLAUDE.md 7장). 단가는 코드에 넣지 않고 설정에서 읽는다 — 가격이 바뀌어도 재배포 없이 설정만 바꾼다.
 */
@ConfigurationProperties(prefix = "app.llm")
public record LlmProperties(
        @DefaultValue("fake") String provider,
        String model,
        @DefaultValue Price price) {

    /** 100만 토큰당 USD. */
    public record Price(
            @DefaultValue("0") BigDecimal inputPerMillionTokens,
            @DefaultValue("0") BigDecimal outputPerMillionTokens) {
    }
}
