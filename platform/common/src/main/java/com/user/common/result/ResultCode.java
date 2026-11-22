package com.user.common.result;

import lombok.Getter;

/**
 * 错误码：1xxxx 认证/用户域，2xxxx 参数域，9xxxx 系统域。
 * 与《代码编写与测试计划》2.5.2 错误码表保持一致。
 */
@Getter
public enum ResultCode {

    SUCCESS(0, "ok"),
    USERNAME_EXISTS(10001, "用户名已存在"),
    LOGIN_FAILED(10002, "用户名或密码错误"),
    CAPTCHA_ERROR(10003, "验证码错误或已过期"),
    USER_DISABLED(10004, "账号已被禁用"),
    LOGIN_LOCKED(10005, "登录失败次数过多，请15分钟后再试"),
    REFRESH_INVALID(10006, "刷新令牌无效或已过期"),
    FORBIDDEN(10007, "无访问权限"),
    UNAUTHORIZED(10008, "未登录或登录已过期"),
    PARAM_INVALID(10009, "参数校验失败"),
    SESSION_KICKED(10010, "该会话已被踢下线"),
    PERM_CHANGED(10011, "权限已变更，请重新登录"),
    SERVICE_UNAVAILABLE(10503, "服务繁忙，请稍后重试"),
    PAGE_PARAM_INVALID(20001, "分页参数非法"),
    SYSTEM_ERROR(90001, "系统内部错误");

    private final int code;
    private final String message;

    ResultCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
