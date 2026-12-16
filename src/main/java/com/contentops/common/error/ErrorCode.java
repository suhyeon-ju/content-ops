package com.contentops.common.error;

import org.springframework.http.HttpStatus;

/**
 * API 에러 코드 규약(CLAUDE.md 6장 표). 클라이언트는 HTTP 상태가 아니라 이 code 로 분기한다.
 * HTTP 상태를 코드에 묶어 두는 이유: 같은 코드가 어떤 곳에서는 400, 어떤 곳에서는 409 로 나가는 일을 막기 위해서다.
 */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "요청 값이 올바르지 않습니다."),
    IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST, "Idempotency-Key 헤더가 필요합니다."),
    INVALID_STATUS_TRANSITION(HttpStatus.BAD_REQUEST, "허용되지 않은 상태 전이입니다."),
    REJECT_REASON_REQUIRED(HttpStatus.BAD_REQUEST, "반려 사유가 필요합니다."),

    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "인증이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없습니다."),

    GENERATION_IN_PROGRESS(HttpStatus.CONFLICT, "이미 생성 요청이 진행 중입니다."),
    DUPLICATE_REQUEST(HttpStatus.CONFLICT, "중복된 요청입니다."),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "다른 요청이 먼저 수정했습니다. 다시 조회 후 시도하세요."),

    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다.");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() {
        return status;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
