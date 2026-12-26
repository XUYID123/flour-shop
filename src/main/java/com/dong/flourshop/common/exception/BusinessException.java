package com.dong.flourshop.common.exception;

import lombok.Getter;

/**
 * 业务用例主动抛出的可预期异常，同时携带 HTTP 状态码与统一业务码。
 */
@Getter
public class BusinessException extends RuntimeException {
    private final Integer code;
    private final String businessCode;

    public BusinessException(String message) {
        this(ErrorCode.BUSINESS_ERROR, message);
    }

    public BusinessException(Integer code, String message) {
        super(message);
        this.code = code == null || code < 400 || code > 599 ? 400 : code;
        this.businessCode = ErrorCode.fromHttpStatus(this.code).name();
    }

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, errorCode.getMessage());
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.code = errorCode.getHttpStatus();
        this.businessCode = errorCode.name();
    }

    public BusinessException(ErrorCode errorCode, Throwable cause) {
        super(errorCode.getMessage(), cause);
        this.code = errorCode.getHttpStatus();
        this.businessCode = errorCode.name();
    }
}
