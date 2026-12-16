package com.contentops.common.error;

/**
 * 도메인·서비스 규칙 위반. 서비스는 HTTP 를 모르고 이 예외만 던지며,
 * HTTP 응답으로의 변환은 {@link GlobalExceptionHandler} 한 곳에서만 한다.
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, errorCode.defaultMessage());
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
