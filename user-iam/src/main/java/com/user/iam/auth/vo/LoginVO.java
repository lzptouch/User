package com.user.iam.auth.vo;

import lombok.Data;

import java.util.List;

@Data
public class LoginVO {

    private String accessToken;

    private String refreshToken;

    /** access 有效期（秒） */
    private Long expiresIn;

    private UserBrief user;

    @Data
    public static class UserBrief {
        private Long id;
        private String username;
        private String nickname;
        private List<String> roles;
        private List<String> perms;
    }
}
