package com.user.iam.auth.service.impl;

import cn.hutool.captcha.CaptchaUtil;
import cn.hutool.captcha.LineCaptcha;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.user.iam.auth.service.CaptchaService;
import com.user.iam.auth.vo.CaptchaVO;
import com.user.common.constant.CacheKeys;
import com.user.common.exception.BizException;
import com.user.common.result.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
@RequiredArgsConstructor
public class CaptchaServiceImpl implements CaptchaService {

    private final StringRedisTemplate redis;

    @Value("${user.captcha.ttl:300}")
    private long ttlSeconds;

    @Override
    public CaptchaVO generate() {
        LineCaptcha captcha = CaptchaUtil.createLineCaptcha(120, 40, 4, 20);
        String uuid = IdUtil.fastSimpleUUID();
        redis.opsForValue().set(CacheKeys.captcha(uuid), captcha.getCode(),
                Duration.ofSeconds(ttlSeconds));
        return new CaptchaVO(uuid, "data:image/png;base64," + captcha.getImageBase64());
    }

    @Override
    public void verify(String uuid, String input) {
        if (StrUtil.isBlank(uuid) || StrUtil.isBlank(input)) {
            throw new BizException(ResultCode.CAPTCHA_ERROR);
        }
        String expect = redis.opsForValue().getAndDelete(CacheKeys.captcha(uuid));
        if (expect == null || !expect.equalsIgnoreCase(input.trim())) {
            throw new BizException(ResultCode.CAPTCHA_ERROR);
        }
    }
}
