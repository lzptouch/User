package com.user.iam.service.impl;

import com.user.common.datascope.DataScope;
import com.user.common.datascope.DataScopeHolder;
import com.user.iam.mapper.DataScopeMapper;
import com.user.iam.mapper.SysOrgMapper;
import com.user.iam.service.DataScopeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 数据权限计算实现。
 *
 * 多角色合并规则（并集 = 可见范围取最大）：
 *   1. 任一角色 ALL            → ALL（放行全部）
 *   2. 存在 ORG_AND_CHILD     → ORG_AND_CHILD，可见机构 = 各角色机构并集
 *   3. 存在 CUSTOM            → CUSTOM，可见机构 = 各角色自定义并集
 *   4. 存在 ORG               → ORG
 *   5. 其余（SELF）            → SELF
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataScopeServiceImpl implements DataScopeService {

    private final DataScopeMapper dataScopeMapper;
    private final SysOrgMapper sysOrgMapper;

    @Override
    public DataScopeHolder resolve(Long userId, Integer userOrgId) {
        DataScopeHolder holder = new DataScopeHolder();
        holder.setUserId(userId);
        holder.setOrgId(userOrgId);
        holder.setScope(DataScope.SELF);

        List<Map<String, Object>> roleScopes = dataScopeMapper.roleScopesOf(userId);
        if (roleScopes == null || roleScopes.isEmpty()) {
            holder.setHash(hash(DataScope.SELF, userOrgId, holder.getOrgs()));
            return holder;
        }

        Set<Integer> orgs = new LinkedHashSet<>();
        boolean all = false;
        boolean child = false;
        boolean custom = false;
        boolean org = false;

        for (Map<String, Object> row : roleScopes) {
            Long roleId = toLong(row.get("roleId"));
            int scopeCode = toInt(row.get("dataScope"), DataScope.SELF.getCode());
            DataScope scope = DataScope.of(scopeCode);
            switch (scope) {
                case ALL:
                    all = true;
                    break;
                case ORG_AND_CHILD:
                    child = true;
                    if (userOrgId != null) {
                        List<Integer> kids = sysOrgMapper.selectChildren(userOrgId);
                        if (kids != null) {
                            orgs.addAll(kids);
                        }
                    }
                    break;
                case CUSTOM:
                    custom = true;
                    List<Integer> customOrgs = dataScopeMapper.customOrgsOf(roleId);
                    if (customOrgs != null) {
                        orgs.addAll(customOrgs);
                    }
                    break;
                case ORG:
                    org = true;
                    if (userOrgId != null) {
                        orgs.add(userOrgId);
                    }
                    break;
                case SELF:
                default:
                    break;
            }
        }

        if (all) {
            holder.setScope(DataScope.ALL);
            holder.setPermitAll(true);
            holder.setOrgs(new ArrayList<>());
        } else if (child) {
            holder.setScope(DataScope.ORG_AND_CHILD);
            holder.setOrgs(new ArrayList<>(orgs));
        } else if (custom) {
            holder.setScope(DataScope.CUSTOM);
            holder.setOrgs(new ArrayList<>(orgs));
        } else if (org) {
            holder.setScope(DataScope.ORG);
            holder.setOrgs(new ArrayList<>(orgs));
        } else {
            holder.setScope(DataScope.SELF);
            holder.setOrgs(new ArrayList<>());
        }
        holder.setHash(hash(holder.getScope(), userOrgId, holder.getOrgs()));
        return holder;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveRoleDataScope(Long roleId, Integer dataScope, List<Integer> orgIds) {
        dataScopeMapper.updateRoleDataScope(roleId, dataScope);
        dataScopeMapper.deleteCustomOrgs(roleId);
        if (dataScope != null && dataScope == DataScope.CUSTOM.getCode() && orgIds != null) {
            for (Integer orgId : new HashSet<>(orgIds)) {
                dataScopeMapper.insertCustomOrg(roleId, orgId);
            }
        }
    }

    @Override
    public void saveFieldPolicy(Long roleId, String tableCode, String columnCode, Integer maskType) {
        dataScopeMapper.upsertFieldPolicy(roleId, tableCode, columnCode, maskType);
    }

    @Override
    public java.util.List<Integer> customOrgsOf(Long roleId) {
        List<Integer> orgs = dataScopeMapper.customOrgsOf(roleId);
        return orgs == null ? new ArrayList<>() : orgs;
    }

    @Override
    public Map<String, Integer> fieldPoliciesOf(Long userId) {        Map<String, Integer> result = new HashMap<>();
        for (Long roleId : dataScopeMapper.roleIdsOf(userId)) {
            for (Map<String, Object> row : dataScopeMapper.fieldPoliciesOf(roleId)) {
                String key = row.get("tableCode") + "." + row.get("columnCode");
                result.put(key, toInt(row.get("maskType"), 1));
            }
        }
        return result;
    }

    /** 范围摘要：权限变更后与 token 中的 ds 不一致即触发重新登录 */
    private String hash(DataScope scope, Integer orgId, List<Integer> orgs) {
        String raw = scope.getCode() + "|" + orgId + "|" + (orgs == null ? "" : orgs.toString());
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", d[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(raw.hashCode());
        }
    }

    private Long toLong(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private int toInt(Object o, int def) {
        return o == null ? def : ((Number) o).intValue();
    }
}
