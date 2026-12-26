package com.dong.flourshop.common.result;

import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.trace.TraceContext;
import lombok.Data;
import org.slf4j.MDC;

import java.io.Serializable;

/**
 * 全站统一 JSON 响应体；HTTP 状态码由 Controller 或 GlobalExceptionHandler 显式设置。
 */
@Data
public class Result<T> implements Serializable {
    private static final long serialVersionUID = 1L;

    private String code;
    private String message;
    private T data;
    private String traceId;

    public static <T> Result<T> success(T data) {
        Result<T> result = new Result<>();
        result.setCode("OK");
        result.setMessage("操作成功");
        result.setData(data);
        result.setTraceId(currentTraceId());
        return result;
    }

    public static Result<Void> ok() {
        return success(null);
    }

    public static <T> Result<T> fail(Integer code, String message) {
        return fail(ErrorCode.fromHttpStatus(code == null ? 500 : code).name(), message);
    }

    public static <T> Result<T> fail(ErrorCode errorCode) {
        return fail(errorCode.name(), errorCode.getMessage());
    }

    public static <T> Result<T> fail(String code, String message) {
        Result<T> result = new Result<>();
        result.setCode(code);
        result.setMessage(message);
        result.setTraceId(currentTraceId());
        return result;
    }

    private static String currentTraceId() {
        String traceId = MDC.get(TraceContext.MDC_KEY);
        return traceId == null ? TraceContext.newId() : traceId;
    }
}
