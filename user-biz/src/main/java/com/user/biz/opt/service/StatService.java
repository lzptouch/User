package com.user.biz.opt.service;

public interface StatService {

    /** 案例7：状态流转同事务累加汇总（CAS 防并发） */
    void changeStatus(Long orderId, Long orgId, int fromStatus, int toStatus);
}
