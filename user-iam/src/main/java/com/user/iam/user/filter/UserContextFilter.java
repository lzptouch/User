package com.user.iam.user.filter;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.user.common.context.UserContext;
import com.user.common.mask.MaskContext;
import com.user.common.result.Result;
import com.user.common.result.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * 信任网关注入的 X-User-Id / X-Perm-Hash（内网隔离，服务端口不对外暴露）。
 * 缺失即 401——即使绕过网关直连，也拿不到身份。
 */
@Component
@RequiredArgsConstructor
public class UserContextFilter extends OncePerRequestFilter {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 字段级脱敏策略缓存（角色字段权限，变更时主动失效） */
    private final com.user.iam.service.ScopeCacheService scopeCacheService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String uri = request.getRequestURI();
        // 健康检查与认证类接口放行（合并 auth-service 后，认证路径也走这个过滤器）
        if (uri.startsWith("/actuator") || uri.startsWith("/api/auth/captcha")
                || uri.startsWith("/api/auth/login") || uri.startsWith("/api/auth/register")
                || uri.startsWith("/api/auth/refresh")) {
            chain.doFilter(request, response);
            return;
        }
        String userId = request.getHeader("X-User-Id");
        String permHash = request.getHeader("X-Perm-Hash");
        if (StrUtil.isBlank(userId)) {
            response.setStatus(401);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(objectMapper.writeValueAsString(Result.fail(ResultCode.UNAUTHORIZED)));
            return;
        }
        try {
            UserContext.set(Long.valueOf(userId), permHash == null ? "" : permHash);
            // 字段级权限：装载当前用户的脱敏策略（角色 × 表 × 列 → 掩码类型）
            MaskContext.set(scopeCacheService.maskPolicies(Long.valueOf(userId)));
            chain.doFilter(request, response);
        } finally {
            UserContext.clear();
            MaskContext.clear();
        }
    }
}
