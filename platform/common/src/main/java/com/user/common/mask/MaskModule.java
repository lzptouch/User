package com.user.common.mask;

import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.BeanPropertyWriter;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.List;

/**
 * 字段级脱敏的 Jackson 模块。
 *
 * <p>作用：把带 {@link MaskField} 注解的属性，替换为按当前用户策略脱敏的序列化器。</p>
 *
 * <p>为什么放在 Jackson 层：脱敏是「输出侧」的策略，不该污染领域对象；
 * 且同一 VO 在不同角色下要返回不同内容，靠序列化阶段按上下文决定最自然。</p>
 */
public class MaskModule extends SimpleModule {

    public MaskModule() {
        super("user-mask-module");
        setSerializerModifier(new BeanSerializerModifier() {
            @Override
            public List<BeanPropertyWriter> changeProperties(SerializationConfig config,
                                                             BeanDescription beanDesc,
                                                             List<BeanPropertyWriter> beanProperties) {
                for (BeanPropertyWriter writer : beanProperties) {
                    Field field = findField(beanDesc.getBeanClass(), writer.getName());
                    if (field == null) {
                        continue;
                    }
                    MaskField mask = field.getAnnotation(MaskField.class);
                    if (mask == null) {
                        continue;
                    }
                    writer.assignSerializer(new MaskingSerializer(mask));
                }
                return beanProperties;
            }
        });
    }

    private static Field findField(Class<?> clazz, String name) {
        Class<?> c = clazz;
        while (c != null && c != Object.class) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    /** 按注解配置的策略脱敏 */
    static class MaskingSerializer extends StdSerializer<Object> {

        private final MaskField mask;

        MaskingSerializer(MaskField mask) {
            super(Object.class);
            this.mask = mask;
        }

        @Override
        public void serialize(Object value, JsonGenerator gen, SerializerProvider provider) throws IOException {
            Integer type = MaskContext.policyOf(mask.table(), mask.column());
            if (type == null) {
                type = mask.defaultType() > 0 ? mask.defaultType() : null;
            }
            if (type == null || value == null) {
                provider.defaultSerializeValue(value, gen);
                return;
            }
            gen.writeString(MaskUtil.mask(type, String.valueOf(value)));
        }
    }
}
