package com.contentops.common.error;

import com.contentops.common.web.TraceIdFilter;
import org.slf4j.MDC;

/**
 * 모든 에러 응답의 본문. {"code", "message", "traceId"} 세 필드로 고정한다.
 * traceId 는 서버 로그와 응답을 이어 주는 열쇠라서, 스택트레이스 대신 이것만 내보낸다.
 */
public record ErrorResponse(String code, String message, String traceId) {

    public static ErrorResponse of(ErrorCode errorCode, String message) {
        return new ErrorResponse(errorCode.name(), message, MDC.get(TraceIdFilter.MDC_KEY));
    }

    public static ErrorResponse of(ErrorCode errorCode) {
        return of(errorCode, errorCode.defaultMessage());
    }
}
