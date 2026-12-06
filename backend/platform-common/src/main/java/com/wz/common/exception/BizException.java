package com.wz.common.exception;

import com.wz.common.api.ErrorCode;

/**
 * 可预期的业务异常，由 GlobalExceptionHandler 转成业务错误码，不打错误日志。
 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    public BizException(ErrorCode errorCode) {
        super(errorCode.message());
        this.errorCode = errorCode;
    }

    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
