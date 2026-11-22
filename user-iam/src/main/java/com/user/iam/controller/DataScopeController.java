package com.user.iam.controller;

import com.user.common.result.Result;
import com.user.iam.annotation.RequiresPerm;
import com.user.iam.mapper.SysOrgMapper;
import com.user.iam.service.DataScopeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据权限管理接口：机构树 + 角色数据范围 + 字段脱敏策略。
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class DataScopeController {

    private final SysOrgMapper sysOrgMapper;
    private final DataScopeService dataScopeService;

    /** 机构树（扁平列表，前端自行组装成树） */
    @GetMapping("/orgs")
    public Result<List<Map<String, Object>>> orgs() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (SysOrgMapper.OrgRow row : sysOrgMapper.listAll()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", row.getId());
            m.put("orgCode", row.getOrgCode());
            m.put("orgName", row.getOrgName());
            m.put("parentId", row.getParentId());
            m.put("level", row.getLevel());
            list.add(m);
        }
        return Result.ok(list);
    }

    /** 保存角色数据范围（含自定义机构集合） */
    @RequiresPerm("role:manage")
    @PutMapping("/roles/{id}/data-scope")
    public Result<Void> saveDataScope(@PathVariable Long id, @RequestBody DataScopeRequest req) {
        dataScopeService.saveRoleDataScope(id, req.getDataScope(), req.getOrgIds());
        return Result.ok(null);
    }

    /** 保存字段脱敏策略 */
    @RequiresPerm("role:manage")
    @PutMapping("/roles/{id}/field-policy")
    public Result<Void> saveFieldPolicy(@PathVariable Long id, @RequestBody FieldPolicyRequest req) {
        dataScopeService.saveFieldPolicy(id, req.getTableCode(), req.getColumnCode(), req.getMaskType());
        return Result.ok(null);
    }

    /** 当前用户的字段脱敏策略（前端可用于提示"部分字段已脱敏"） */
    @GetMapping("/my/field-policies")
    public Result<Map<String, Integer>> myFieldPolicies() {
        Long uid = com.user.common.context.UserContext.get();
        return Result.ok(uid == null ? new LinkedHashMap<>() : dataScopeService.fieldPoliciesOf(uid));
    }

    public static class DataScopeRequest {
        private Integer dataScope;
        private List<Integer> orgIds;

        public Integer getDataScope() { return dataScope; }
        public void setDataScope(Integer dataScope) { this.dataScope = dataScope; }
        public List<Integer> getOrgIds() { return orgIds; }
        public void setOrgIds(List<Integer> orgIds) { this.orgIds = orgIds; }
    }

    public static class FieldPolicyRequest {
        private String tableCode;
        private String columnCode;
        private Integer maskType;

        public String getTableCode() { return tableCode; }
        public void setTableCode(String tableCode) { this.tableCode = tableCode; }
        public String getColumnCode() { return columnCode; }
        public void setColumnCode(String columnCode) { this.columnCode = columnCode; }
        public Integer getMaskType() { return maskType; }
        public void setMaskType(Integer maskType) { this.maskType = maskType; }
    }
}
