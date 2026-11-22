package com.user.iam.auth.service.impl;

import com.user.iam.mapper.SysLoginLogMapper;
import com.user.iam.auth.service.LoginLogService;
import com.user.common.entity.SysLoginLog;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoginLogServiceImpl implements LoginLogService {

    private final SysLoginLogMapper loginLogMapper;

    @Async
    @Override
    public void recordAsync(Long userId, String username, String ip, boolean success, String message) {
        try {
            SysLoginLog log = new SysLoginLog();
            log.setUserId(userId);
            log.setUsername(username);
            log.setIp(ip);
            log.setSuccess(success ? 1 : 0);
            log.setMessage(message);
            log.setCreatedAt(LocalDateTime.now());
            loginLogMapper.insert(log);
        } catch (Exception e) {
            log.warn("login log insert failed: {}", e.getMessage());
        }
    }
}
