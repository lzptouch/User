package com.user.iam.auth.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class CaptchaVO {

    /** 验证码标识，提交时回传 */
    private String uuid;

    /** base64 图片（data:image/png;base64,...） */
    private String img;
}
