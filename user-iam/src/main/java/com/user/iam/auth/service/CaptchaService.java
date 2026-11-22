package com.user.iam.auth.service;

import com.user.iam.auth.vo.CaptchaVO;

public interface CaptchaService {

    CaptchaVO generate();

    /** 一次性校验：原子取删，不匹配或过期都报同一错误码 */
    void verify(String uuid, String input);
}
