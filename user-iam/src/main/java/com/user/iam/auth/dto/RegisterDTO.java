package com.user.iam.auth.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

@Data
public class RegisterDTO {

    @NotBlank(message = "用户名不能为空")
    @Pattern(regexp = "^[a-zA-Z]\\w{3,15}$", message = "4-16位字母数字下划线，字母开头")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Pattern(regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).{8,20}$",
            message = "8-20位，至少含大写、小写字母和数字")
    private String password;

    @NotBlank(message = "确认密码不能为空")
    private String confirmPassword;

    @Size(min = 2, max = 16, message = "2-16个字符")
    private String nickname;

    @NotBlank(message = "验证码标识不能为空")
    private String captchaUuid;

    @NotBlank(message = "验证码不能为空")
    private String captchaCode;
}
