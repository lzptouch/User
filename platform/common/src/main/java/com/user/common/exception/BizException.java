package com.user.common.exception;

import com.user.common.result.ResultCode;
import lombok.Getter;

/**
 * 业务异常：Controller/Service 只抛这一种，由 GlobalExceptionHandler 统一转 Result。
 */
@Getter
public class BizException extends RuntimeException {

    private final int code;

    public BizException(ResultCode rc) {
        super(rc.getMessage());
        this.code = rc.getCode();
    }

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }
}
