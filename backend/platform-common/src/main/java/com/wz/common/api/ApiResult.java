package com.wz.common.api;

/**
 * 统一响应体。业务失败也返回 200 + 非 0 code。
 */
public record ApiResult<T>(int code, String message, T data) {

    public static <T> ApiResult<T> ok(T data) {
        return new ApiResult<>(ErrorCode.OK.code(), ErrorCode.OK.message(), data);
    }

    public static ApiResult<Void> ok() {
        return new ApiResult<>(ErrorCode.OK.code(), ErrorCode.OK.message(), null);
    }

    public static <T> ApiResult<T> fail(ErrorCode errorCode) {
        return new ApiResult<>(errorCode.code(), errorCode.message(), null);
    }

    public static <T> ApiResult<T> fail(ErrorCode errorCode, String message) {
        return new ApiResult<>(errorCode.code(), message, null);
    }

    public static <T> ApiResult<T> fail(int code, String message) {
        return new ApiResult<>(code, message, null);
    }

    public boolean success() {
        return code == ErrorCode.OK.code();
    }
}
