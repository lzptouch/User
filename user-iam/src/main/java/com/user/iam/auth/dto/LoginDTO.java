package com.user.iam.auth.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;

@Data
public class LoginDTO {

    @NotBlank(message = "不能为空")
    private String username;

    @NotBlank(message = "不能为空")
    private String password;

    @NotBlank(message = "验证码标识不能为空")
    private String captchaUuid;

    @NotBlank(message = "验证码不能为空")
    private String captchaCode;

    /** true 时 refresh 30 天，默认 7 天 */
    private Boolean rememberMe = false;
}
