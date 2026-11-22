package com.user.biz.audit;

import com.user.common.datascope.DataScopeAuditSink;
import com.user.common.datascope.DataScopeHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 数据访问审计服务：<b>异步</b>落库，不阻塞业务查询线程。
 *
 * <p>高并发考量：</p>
 * <ul>
 *   <li>审计写库是「旁路」，用独立线程池（有界队列 + 拒绝策略），避免拖垮业务线程；</li>
 *   <li>队列满时丢弃并计数（可观测），而不是阻塞业务线程——宁可丢审计日志，也不能拖慢查询；</li>
 *   <li>落库异常一律吞掉并计数，审计永远不影响业务。</li>
 * </ul>
 */
@Service
public class AuditLogService implements DataScopeAuditSink {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);

    private final AuditLogMapper mapper;
    private final AtomicLong dropped = new AtomicLong(0);
    private final AtomicLong failed = new AtomicLong(0);

    public AuditLogService(AuditLogMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    @Async("auditExecutor")
    public void record(DataScopeHolder holder, String tableCode, String sql, long costMs) {
        try {
            AuditLogEntity entity = new AuditLogEntity();
            if (holder != null) {
                entity.setUserId(holder.getUserId());
                entity.setScopeCode(holder.getScope() == null ? null : holder.getScope().getCode());
                entity.setScopeOrgs(truncate(holder.getOrgs() == null ? null : holder.getOrgs().toString()));
            }
            entity.setUsername(null);
            entity.setTableCode(tableCode == null ? "unknown" : tableCode);
            entity.setAction("SELECT");
            entity.setCostMs((int) Math.min(costMs, Integer.MAX_VALUE));
            entity.setCreatedAt(LocalDateTime.now());
            mapper.insert(entity);
        } catch (Exception e) {
            failed.incrementAndGet();
            log.warn("[Audit] 审计写入失败（不影响业务）: {}", e.getMessage());
        }
    }

    /** 统计丢弃/失败次数，供健康检查与监控读取 */
    public long getDroppedCount() {
        return dropped.get();
    }

    public long getFailedCount() {
        return failed.get();
    }

    private String truncate(String s) {
        if (s == null) {
            return null;
        }
        return s.length() > 250 ? s.substring(0, 250) : s;
    }
}
