package com.user.biz.audit;

import java.time.LocalDateTime;

/**
 * 数据访问审计实体（对应表 biz_audit_log）。
 * 写入路径：DataScopeInterceptor 命中受控表时异步落库。
 */
public class AuditLogEntity {

    private Long id;
    private Long userId;
    private String username;
    private Integer scopeCode;
    private String scopeOrgs;
    private String tableCode;
    private String action;
    private Integer rowCount;
    private Integer costMs;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public Integer getScopeCode() {
        return scopeCode;
    }

    public void setScopeCode(Integer scopeCode) {
        this.scopeCode = scopeCode;
    }

    public String getScopeOrgs() {
        return scopeOrgs;
    }

    public void setScopeOrgs(String scopeOrgs) {
        this.scopeOrgs = scopeOrgs;
    }

    public String getTableCode() {
        return tableCode;
    }

    public void setTableCode(String tableCode) {
        this.tableCode = tableCode;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public Integer getRowCount() {
        return rowCount;
    }

    public void setRowCount(Integer rowCount) {
        this.rowCount = rowCount;
    }

    public Integer getCostMs() {
        return costMs;
    }

    public void setCostMs(Integer costMs) {
        this.costMs = costMs;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
