package com.user.common.context;

/**
 * 请求级上下文：网关注入 X-User-Id / X-Perm-Hash，过滤器写入，请求结束清理。
 */
public final class UserContext {

    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> PERM_HASH = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(Long userId, String permHash) {
        USER_ID.set(userId);
        PERM_HASH.set(permHash);
    }

    public static Long get() {
        return USER_ID.get();
    }

    public static String getPermHash() {
        return PERM_HASH.get();
    }

    public static void clear() {
        USER_ID.remove();
        PERM_HASH.remove();
    }
}
