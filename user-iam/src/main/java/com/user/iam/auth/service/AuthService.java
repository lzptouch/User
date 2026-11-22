package com.user.iam.auth.service;

import com.user.iam.auth.dto.LoginDTO;
import com.user.iam.auth.dto.RefreshDTO;
import com.user.iam.auth.dto.RegisterDTO;
import com.user.iam.auth.vo.CaptchaVO;
import com.user.iam.auth.vo.LoginVO;

public interface AuthService {

    CaptchaVO captcha();

    void register(RegisterDTO dto);

    LoginVO login(LoginDTO dto, String ip);

    LoginVO refresh(RefreshDTO dto);

    /** 登出当前设备：access 进 jti 黑名单 + 删除该 refresh */
    void logout(String accessToken, String refreshToken);
}
