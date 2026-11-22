package com.user.common.mask;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 字段级脱敏注解：标注需要按「角色字段权限」脱敏的字段。
 *
 * <p>用法：</p>
 * <pre>
 * &#64;MaskField(table = "sys_user", column = "phone")
 * private String phone;
 * </pre>
 *
 * <p>脱敏规则来自 {@code sys_field_permission}（角色 × 表 × 列 → 掩码类型），
 * 当前用户的策略由 {@link MaskContext} 在请求入口装载（见 iam 的 DataScopeFilter 链路）。</p>
 */
@Documented
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface MaskField {

    /** 逻辑表名，如 sys_user */
    String table();

    /** 列名，如 phone */
    String column();

    /** 无策略时的兜底掩码类型（1全脱敏 2手机号 3姓名 4金额），null 表示不脱敏 */
    int defaultType() default 0;
}
