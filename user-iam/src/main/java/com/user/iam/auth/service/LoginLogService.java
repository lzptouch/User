package com.user.iam.auth.service;

public interface LoginLogService {

    /** 异步落库，不阻塞登录主流程 */
    void recordAsync(Long userId, String username, String ip, boolean success, String message);
}
