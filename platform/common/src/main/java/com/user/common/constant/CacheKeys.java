package com.user.common.constant;

/**
 * Redis key 唯一真相源：业务代码禁止裸拼字符串。
 * 命名规范：<域>:<对象>:<标识>
 */
public final class CacheKeys {

    private CacheKeys() {
    }

    /** refresh token 主体：jti -> userId，TTL 7d */
    public static String refresh(String jti) {
        return "token:refresh:" + jti;
    }

    /** 按用户索引其全部 refresh jti，便于批量踢下线 */
    public static String userRefresh(Long userId) {
        return "token:user:" + userId;
    }

    /** 踢下线时间戳（ms），access 的 iat < kickAt 即作废，TTL 2h */
    public static String kickAt(Long userId) {
        return "token:kick:" + userId;
    }

    /** 单 jti 黑名单（"仅登出当前设备"），TTL 为 access 剩余时间 */
    public static String blacklistJti(String jti) {
        return "token:blacklist:" + jti;
    }

    /** 图形验证码，一次性，TTL 5min */
    public static String captcha(String uuid) {
        return "captcha:" + uuid;
    }

    /** 登录失败计数，TTL 15min（首次失败时设置） */
    public static String loginFail(String username) {
        return "login:fail:" + username;
    }

    /** RBAC 权限缓存（Set<permCode>），TTL 30min，变更主动 DEL */
    public static String permUser(Long userId) {
        return "perm:user:" + userId;
    }

    /** 令牌桶限流 */
    public static String rate(String ip, String path) {
        return "rate:" + ip + ":" + path;
    }

    /** 数据权限（行级）缓存：userId -> scope 明细 JSON，TTL 30min，变更主动 DEL */
    public static String dataScope(Long userId) {
        return "perm:scope:" + userId;
    }

    /** 字段脱敏策略缓存：userId -> {表.列: 脱敏类型} */
    public static String fieldMask(Long userId) {
        return "mask:field:" + userId;
    }

    /** 机构子树缓存：orgId -> 子机构 id 列表（数据权限「本机构及下级」用） */
    public static String orgChildren(Integer orgId) {
        return "org:children:" + orgId;
    }

    /** 幂等键（网关层防重复提交） */
    public static String idem(String key) {
        return "idem:" + key;
    }

    /** 权限失效广播频道（多副本同步清本地缓存） */
    public static String channelPermEvict() {
        return "perm:evict";
    }
}
