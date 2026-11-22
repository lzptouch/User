package com.user.common.config;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

/**
 * 全局 JSON 反序列化整形：String 字段 trim，空串（""）统一转为 null。
 *
 * 背景（浏览器 E2E 实测发现）：前端表单可选项未填时发送 ""，Jackson 原样落进 DTO，
 * 而 Bean Validation 的 @Pattern/@Length 对 "" 同样生效（仅放过 null），
 * 导致创建用户时报 10009「phone 手机号格式不正确」——虽然用户根本没填手机号。
 *
 * 注意坑（修复过程实测）：@InitBinder + StringTrimmerEditor 只对 form/query 绑定生效，
 * @RequestBody JSON 走 Jackson，必须用反序列化器处理——两层各管一段，缺一不可。
 */
@Configuration
public class JacksonConfig {

    /**
     * 字段级脱敏模块：把带 {@code @MaskField} 的属性按当前用户的字段权限脱敏。
     * （字段级权限此前只有注解没有接入点，本轮补齐后手机号按角色策略脱敏）
     */
    @Bean
    public com.user.common.mask.MaskModule maskModule() {
        return new com.user.common.mask.MaskModule();
    }

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer trimStringAndEmptyToNull() {
        return builder -> builder.deserializerByType(String.class, new JsonDeserializer<String>() {
            @Override
            public String deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
                String v = p.getValueAsString();
                if (v == null) {
                    return null;
                }
                v = v.trim();
                return v.isEmpty() ? null : v;
            }
        });
    }
}
