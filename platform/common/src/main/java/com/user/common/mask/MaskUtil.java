package com.user.common.mask;

/**
 * 掩码工具（字段级权限的实际生效逻辑）。
 *
 * <p>掩码类型：1 全脱敏 / 2 手机号 / 3 姓名 / 4 金额。</p>
 */
public final class MaskUtil {

    private MaskUtil() {
    }

    public static String mask(int type, String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw;
        }
        switch (type) {
            case 1:                       // 全脱敏
                return "***";
            case 2:                       // 手机号：138****8000
                return raw.length() >= 7
                        ? raw.substring(0, 3) + "****" + raw.substring(raw.length() - 4)
                        : "***";
            case 3: {                     // 姓名：张* / ******
                if (raw.length() <= 1) {
                    return "*";
                }
                StringBuilder sb = new StringBuilder();
                sb.append(raw.charAt(0));
                for (int i = 1; i < raw.length(); i++) {
                    sb.append('*');
                }
                return sb.toString();
            }
            case 4:                       // 金额：只保留区间
                return "***";
            default:
                return raw;
        }
    }
}
