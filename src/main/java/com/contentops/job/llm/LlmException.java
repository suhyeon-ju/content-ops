package com.contentops.job.llm;

/**
 * LLM 호출 실패. retryable 을 호출 쪽이 아니라 여기서 정하는 이유: 어떤 실패가 일시적인지
 * (429·5xx·타임아웃) 아는 것은 공급자별 구현뿐이다. 400·401 같은 실패를 재시도하면 비용과 시간만 버린다.
 */
public class LlmException extends RuntimeException {

    private final String errorCode;
    private final boolean retryable;

    public LlmException(String errorCode, boolean retryable, String message) {
        super(message);
        this.errorCode = errorCode;
        this.retryable = retryable;
    }

    public LlmException(String errorCode, boolean retryable, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.retryable = retryable;
    }

    public String errorCode() {
        return errorCode;
    }

    public boolean retryable() {
        return retryable;
    }
}
