package com.user.common.web;

import com.user.common.constant.CacheKeys;
import com.user.common.datascope.DataScope;
import com.user.common.datascope.DataScopeContext;
import com.user.common.datascope.DataScopeHolder;
import com.user.common.mask.MaskContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * 数据权限上下文过滤器：解析网关注入的 X-Scope-* 头，构建 ThreadLocal 上下文。
 *
 * 头约定（网关 → 下游）：
 *   X-User-Id     当前用户 id
 *   X-Scope-Code  数据范围枚举 code（1全部 2本机构 3本机构及下级 4仅本人 5自定义）
 *   X-Scope-Orgs  可见机构 id 列表（逗号分隔；SCOPE=2/3/5 时有值）
 *   X-Scope-Hash  范围摘要（权限变更后与 Redis 中的不一致 → 网关直接拒绝）
 *   X-Mask-Policies  字段脱敏策略（Base64 的 JSON，key="表.列" value=类型）
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class DataScopeFilter extends OncePerRequestFilter {

    public static final String H_USER = "X-User-Id";
    public static final String H_SCOPE_CODE = "X-Scope-Code";
    public static final String H_SCOPE_ORGS = "X-Scope-Orgs";
    public static final String H_SCOPE_HASH = "X-Scope-Hash";
    public static final String H_MASK = "X-Mask-Policies";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, java.io.IOException {
        try {
            DataScopeHolder holder = new DataScopeHolder();
            String uid = request.getHeader(H_USER);
            if (uid != null && !uid.isEmpty()) {
                try {
                    holder.setUserId(Long.valueOf(uid));
                } catch (NumberFormatException ignored) {
                    // 非法头 → 视为无身份，走 fail-closed
                }
            }
            Integer code = parseInt(request.getHeader(H_SCOPE_CODE));
            holder.setScope(DataScope.of(code));
            holder.setOrgId(parseInt(request.getHeader("X-User-Org")));
            holder.setHash(request.getHeader(H_SCOPE_HASH));
            holder.setOrgs(parseOrgs(request.getHeader(H_SCOPE_ORGS)));
            holder.setPermitAll(holder.getScope() == DataScope.ALL);
            DataScopeContext.set(holder);

            Map<String, Integer> policies = parseMask(request.getHeader(H_MASK));
            MaskContext.set(policies);

            chain.doFilter(request, response);
        } finally {
            DataScopeContext.clear();     // 必须清理：线程池会复用线程
            MaskContext.clear();
        }
    }

    private Integer parseInt(String s) {
        if (s == null || s.isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private java.util.List<Integer> parseOrgs(String s) {
        java.util.List<Integer> list = new java.util.ArrayList<>();
        if (s == null || s.isEmpty()) {
            return list;
        }
        for (String part : s.split(",")) {
            Integer v = parseInt(part.trim());
            if (v != null) {
                list.add(v);
            }
        }
        return list;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Integer> parseMask(String base64) {
        if (base64 == null || base64.isEmpty()) {
            return new HashMap<>();
        }
        try {
            String json = new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8);
            Map<String, Integer> map = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readValue(json, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Integer>>() {});
            return map == null ? new HashMap<>() : map;
        } catch (Exception e) {
            return new HashMap<>();
        }
    }
}
