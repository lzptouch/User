package com.user.common.datascope;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * 数据范围（行级权限）枚举。
 *
 * 与「功能权限 RBAC」正交：
 *   功能权限回答「能不能调这个接口」，数据权限回答「能看到哪些行、哪些字段」。
 * 两者必须同时通过——接口层由 @RequiresPerm 把关，数据层由本枚举 + SQL 改写把关。
 */
public enum DataScope {

    /** 全部数据（省厅级 / 超级管理员）：跳过 SQL 改写 */
    ALL(1, "全部数据"),
    /** 本机构数据：org_id = 本人机构 */
    ORG(2, "本机构数据"),
    /** 本机构及下级：org_id IN (子机构集合) */
    ORG_AND_CHILD(3, "本机构及下级"),
    /** 仅本人数据：user_id = 本人 */
    SELF(4, "仅本人数据"),
    /** 自定义机构范围：org_id IN (角色配置集合) */
    CUSTOM(5, "自定义机构范围");

    private final int code;
    private final String label;

    DataScope(int code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 序列化为数字 code（网关/缓存都按数字处理，避免枚举名与 code 混用） */
    @JsonValue
    public int getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    @JsonCreator
    public static DataScope of(Integer code) {
        if (code == null) {
            return SELF;                       // fail-closed：未知范围按最严格处理
        }
        for (DataScope s : values()) {
            if (s.code == code) {
                return s;
            }
        }
        return SELF;
    }
}
