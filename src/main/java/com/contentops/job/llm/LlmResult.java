package com.contentops.job.llm;

/** LLM 응답 본문과 과금 기준 토큰 수. 비용은 워커가 단가 설정으로 계산한다(클라이언트는 가격을 모른다). */
public record LlmResult(String text, int promptTokens, int completionTokens) {
}
