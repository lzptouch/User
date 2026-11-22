package com.user.iam.user.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class ResetPasswordVO {

    /** 重置后的新密码，仅本次返回，不落日志 */
    private String newPassword;
}
