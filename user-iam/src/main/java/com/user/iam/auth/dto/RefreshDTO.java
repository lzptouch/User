package com.user.iam.auth.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;

@Data
public class RefreshDTO {

    @NotBlank(message = "刷新令牌不能为空")
    private String refreshToken;
}
