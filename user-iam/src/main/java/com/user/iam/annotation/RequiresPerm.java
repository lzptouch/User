package com.user.iam.annotation;

import java.lang.annotation.*;

/**
 * 接口级权限点：方法上标注，由 PermAspect 校验。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequiresPerm {

    /** 权限码，如 user:manage */
    String value();
}
