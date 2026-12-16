package com.contentops.job.llm;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 기본 구현. 네트워크·키 없이 결정적인 결과를 돌려준다(로컬·테스트·CI 용).
 * 토큰 수는 "글자 4개 ≈ 1토큰" 근사치다. 실제 과금 토큰과 다르다는 점을 감안해 비용 수치는 실험용으로만 본다.
 */
@Component
@ConditionalOnProperty(name = "app.llm.provider", havingValue = "fake", matchIfMissing = true)
public class FakeLlmClient implements LlmClient {

    @Override
    public LlmResult generate(String prompt) {
        String text = "[fake-llm] 아래 요청으로 생성한 본문입니다.\n\n" + prompt;
        return new LlmResult(text, approxTokens(prompt), approxTokens(text));
    }

    private static int approxTokens(String s) {
        return Math.max(1, (s.length() + 3) / 4);
    }
}
