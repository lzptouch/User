package com.user.biz.opt.service.impl;

import com.user.biz.opt.mapper.after.OrderMapperAfter;
import com.user.biz.opt.mapper.after.StatMapper;
import com.user.biz.opt.service.StatService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class StatServiceImpl implements StatService {

    private final OrderMapperAfter orderMapperAfter;
    private final StatMapper statMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(Long orderId, Long orgId, int fromStatus, int toStatus) {
        int n = orderMapperAfter.updateStatusCas(orderId, fromStatus, toStatus);
        if (n == 0) {
            throw new IllegalStateException("工单状态已变更，请刷新后重试");
        }
        LocalDate today = LocalDate.now();
        statMapper.incr(today, orgId, fromStatus, -1);
        statMapper.incr(today, orgId, toStatus, 1);
    }
}
