package com.user.iam.auth.controller;

import cn.hutool.core.util.StrUtil;
import com.user.iam.auth.dto.LoginDTO;
import com.user.iam.auth.dto.RefreshDTO;
import com.user.iam.auth.dto.RegisterDTO;
import com.user.iam.auth.service.AuthService;
import com.user.iam.auth.vo.CaptchaVO;
import com.user.iam.auth.vo.LoginVO;
import com.user.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @GetMapping("/captcha")
    public Result<CaptchaVO> captcha() {
        return Result.ok(authService.captcha());
    }

    @PostMapping("/register")
    public Result<Void> register(@Validated @RequestBody RegisterDTO dto) {
        authService.register(dto);
        return Result.ok();
    }

    @PostMapping("/login")
    public Result<LoginVO> login(@Validated @RequestBody LoginDTO dto, HttpServletRequest request) {
        return Result.ok(authService.login(dto, clientIp(request)));
    }

    @PostMapping("/refresh")
    public Result<LoginVO> refresh(@Validated @RequestBody RefreshDTO dto) {
        return Result.ok(authService.refresh(dto));
    }

    /** 登出当前设备：带 Authorization（access）与可选 refreshToken */
    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @RequestBody(required = false) RefreshDTO body) {
        String accessToken = resolveToken(authorization);
        String refreshToken = body == null ? null : body.getRefreshToken();
        authService.logout(accessToken, refreshToken);
        return Result.ok();
    }

    static String resolveToken(String authorization) {
        if (StrUtil.isBlank(authorization)) {
            return null;
        }
        return authorization.startsWith("Bearer ") ? authorization.substring(7) : authorization;
    }

    private String clientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Real-IP");
        if (StrUtil.isNotBlank(ip)) {
            return ip;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StrUtil.isNotBlank(forwarded)) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
