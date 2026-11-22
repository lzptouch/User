package com.user.common.exception;

import com.user.common.result.Result;
import com.user.common.result.ResultCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import javax.servlet.http.HttpServletResponse;
import java.util.stream.Collectors;

/**
 * 统一异常出口：技术细节只进日志，响应里绝不出现 SQL、堆栈、类名。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public Result<Void> biz(BizException e, HttpServletResponse response) {
        log.warn("biz error code={} msg={}", e.getCode(), e.getMessage());
        response.setStatus(httpStatusOf(e.getCode()));
        return Result.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public Result<Void> valid(BindException e, HttpServletResponse response) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + " " + fe.getDefaultMessage())
                .collect(Collectors.joining("; "));
        response.setStatus(400);
        return Result.fail(ResultCode.PARAM_INVALID.getCode(), detail);
    }

    /** 唯一索引兜底：并发注册/重复插入走到这里 */
    @ExceptionHandler(DuplicateKeyException.class)
    public Result<Void> duplicate(DuplicateKeyException e, HttpServletResponse response) {
        log.warn("duplicate key: {}", e.getMessage());
        response.setStatus(409);
        return Result.fail(ResultCode.USERNAME_EXISTS);
    }

    @ExceptionHandler(Exception.class)
    public Result<Void> unknown(Exception e, HttpServletResponse response) {
        log.error("system error", e);
        response.setStatus(500);
        return Result.fail(ResultCode.SYSTEM_ERROR);
    }

    private int httpStatusOf(int code) {
        switch (code) {
            case 10002:
            case 10006:
            case 10008:
            case 10010:
            case 10011:
                return 401;
            case 10004:
            case 10007:
                return 403;
            case 10005:
                return 429;
            case 10001:
                return 409;
            default:
                return 400;
        }
    }
}
