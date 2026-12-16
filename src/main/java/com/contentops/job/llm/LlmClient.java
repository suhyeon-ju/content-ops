package com.contentops.job.llm;

/**
 * 외부 LLM 호출 경계. 구현은 app.llm.provider 로 고른다(fake 기본, gemini).
 * 인터페이스로 격리한 이유: API 키 없이도 테스트·CI 가 돌고, 워커 로직(재시도·계측)을 실제 네트워크 없이 검증할 수 있다.
 */
public interface LlmClient {

    /**
     * @throws LlmException 호출 실패. retryable 로 재시도할지 바로 실패시킬지를 알려 준다.
     */
    LlmResult generate(String prompt);
}
