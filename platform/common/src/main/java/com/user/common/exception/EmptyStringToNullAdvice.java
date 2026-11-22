package com.user.common.exception;

import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 全局入参整形：所有 String 入参 trim，空串（""）统一转为 null。
 *
 * 背景（浏览器 E2E 实测发现）：前端表单可选项未填时发送空字符串，
 * 而 Bean Validation 的 @Pattern/@Length 对 "" 同样生效（仅放过 null），
 * 导致创建用户时报 10009「phone 手机号格式不正确」——虽然用户根本没填手机号。
 * 用 Spring 标准的 StringTrimmerEditor(true) 在绑定层解决，而不是逐字段手写。
 */
@RestControllerAdvice
public class EmptyStringToNullAdvice {

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        // true = trim 后为空串时置为 null
        binder.registerCustomEditor(String.class, new StringTrimmerEditor(true));
    }
}
