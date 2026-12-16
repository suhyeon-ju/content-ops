package com.contentops.content.domain;

import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;

/** 전이표({@link ContentStatus})가 허용하지 않는 상태 변경. GlobalExceptionHandler 가 400 으로 바꾼다. */
public class InvalidStatusTransitionException extends BusinessException {

    public InvalidStatusTransitionException(ContentStatus from, ContentStatus to) {
        super(ErrorCode.INVALID_STATUS_TRANSITION,
                from + " 상태에서는 " + to + " 으로 바꿀 수 없습니다.");
    }
}
