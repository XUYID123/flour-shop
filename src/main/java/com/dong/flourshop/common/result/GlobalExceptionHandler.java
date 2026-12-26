package com.dong.flourshop.common.result;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.ResultCodeContext;
import com.dong.flourshop.common.logging.ServletResultCodes;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Spring MVC 统一异常与响应业务码出口：禁止向客户端暴露堆栈、SQL 或内部细节。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter method, Class<? extends HttpMessageConverter<?>> converter) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter method, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converter,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof Result<?> result && request instanceof ServletServerHttpRequest servlet) {
            ServletResultCodes.record(servlet.getServletRequest(), result.getCode());
        }
        return body;
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusinessException(BusinessException e) {
        ServletResultCodes.record(e.getBusinessCode());
        if (e.getCode() >= 500) {
            log.error("event=DEPENDENCY_FAILURE code={}", e.getBusinessCode(), e);
        }
        var response = ResponseEntity.status(e.getCode());
        if (ErrorCode.RATE_LIMITED.name().equals(e.getBusinessCode())) {
            response.header(HttpHeaders.RETRY_AFTER, "1");
        }
        return response.body(Result.fail(e.getBusinessCode(), e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleUnknownException(Exception e) {
        ServletResultCodes.record(ErrorCode.INTERNAL_ERROR.name());
        log.error("event=SYSTEM_FAILURE code={}", ErrorCode.INTERNAL_ERROR.name(), e);
        return ResponseEntity.internalServerError()
                .body(Result.fail(ErrorCode.INTERNAL_ERROR.name(), ErrorCode.INTERNAL_ERROR.getMessage()));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        request.setAttribute(ResultCodeContext.ATTRIBUTE, ErrorCode.VALIDATION_ERROR.name(), WebRequest.SCOPE_REQUEST);
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getDefaultMessage())
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElse(ErrorCode.VALIDATION_ERROR.getMessage());
        return new ResponseEntity<>(Result.fail(ErrorCode.VALIDATION_ERROR.name(), message), headers, status);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ErrorCode errorCode = ErrorCode.fromHttpStatus(status.value());
        request.setAttribute(ResultCodeContext.ATTRIBUTE, errorCode.name(), WebRequest.SCOPE_REQUEST);
        return new ResponseEntity<>(Result.fail(errorCode.name(), errorCode.getMessage()), headers, status);
    }
}
