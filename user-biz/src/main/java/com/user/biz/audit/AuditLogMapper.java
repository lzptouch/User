package com.user.biz.audit;

import org.apache.ibatis.annotations.Param;

/**
 * 数据访问审计 Mapper（表 biz_audit_log）。
 */
public interface AuditLogMapper {

    int insert(@Param("log") AuditLogEntity log);
}
