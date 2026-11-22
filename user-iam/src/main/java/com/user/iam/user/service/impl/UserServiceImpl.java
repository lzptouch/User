package com.user.iam.user.service.impl;

import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.user.common.context.UserContext;
import com.user.common.entity.SysRole;
import com.user.common.entity.SysUser;
import com.user.common.entity.SysUserRole;
import com.user.common.exception.BizException;
import com.user.common.result.ResultCode;
import com.user.common.security.TokenStore;
import com.user.common.util.JwtUtils;
import com.user.iam.user.dto.*;
import com.user.iam.mapper.PermQueryMapper;
import com.user.iam.mapper.SysRoleMapper;
import com.user.iam.mapper.SysUserMapper;
import com.user.iam.mapper.SysUserRoleMapper;
import com.user.iam.user.service.PermCacheService;
import com.user.iam.user.service.UserService;
import com.user.common.result.PageResult;
import com.user.iam.user.vo.ResetPasswordVO;
import com.user.iam.user.vo.UserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final PermQueryMapper permQueryMapper;
    private final PermCacheService permCacheService;
    private final TokenStore tokenStore;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;

    @Value("${user.page.max-size:100}")
    private int maxPageSize;

    @Override
    public PageResult<UserVO> page(UserQueryDTO q) {
        int num = Math.max(q.getPageNum() == null ? 1 : q.getPageNum(), 1);
        int size = Math.min(Math.max(q.getPageSize() == null ? 10 : q.getPageSize(), 1), maxPageSize);

        Page<SysUser> page = new Page<>(num, size);
        IPage<SysUser> result = userMapper.selectPage(page, Wrappers.<SysUser>lambdaQuery()
                .eq(q.getStatus() != null, SysUser::getStatus, q.getStatus())
                .and(StrUtil.isNotBlank(q.getKeyword()), w -> w
                        .like(SysUser::getUsername, q.getKeyword())
                        .or().like(SysUser::getNickname, q.getKeyword())
                        .or().like(SysUser::getPhone, q.getKeyword()))
                .orderByDesc(SysUser::getCreatedAt));

        List<SysUser> records = result.getRecords();
        Map<Long, List<SysRole>> rolesByUser = batchRoles(
                records.stream().map(SysUser::getId).collect(Collectors.toList()));

        List<UserVO> rows = records.stream().map(u -> toVO(u, rolesByUser.get(u.getId())))
                .collect(Collectors.toList());
        return PageResult.of(rows, result.getTotal(), num, size);
    }

    @Override
    public UserVO getById(Long id) {
        SysUser user = mustExist(id);
        return toVO(user, rolesOf(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserVO create(UserCreateDTO dto) {
        List<SysRole> roles = mustExistRoles(dto.getRoleIds());
        SysUser user = new SysUser();
        user.setUsername(dto.getUsername());
        user.setPassword(passwordEncoder.encode(dto.getPassword()));
        user.setNickname(dto.getNickname());
        user.setPhone(dto.getPhone());
        user.setEmail(dto.getEmail());
        user.setStatus(1);
        userMapper.insert(user); // 并发重复用户名由 uk_username + DuplicateKeyException 兜底
        roles.forEach(r -> userRoleMapper.insert(new SysUserRole(user.getId(), r.getId())));
        return toVO(user, roles);
    }

    @Override
    public void update(Long id, UserUpdateDTO dto) {
        mustExist(id);
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, id)
                .set(StrUtil.isNotBlank(dto.getNickname()), SysUser::getNickname, dto.getNickname())
                .set(SysUser::getPhone, dto.getPhone())
                .set(SysUser::getEmail, dto.getEmail()));
    }

    @Override
    public void updateStatus(Long id, Integer status) {
        mustExist(id);
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException(ResultCode.PARAM_INVALID.getCode(), "status 只能是 0 或 1");
        }
        if (status == 0 && Objects.equals(UserContext.get(), id)) {
            throw new BizException(ResultCode.PARAM_INVALID.getCode(), "不能禁用自己的账号");
        }
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, id).set(SysUser::getStatus, status));
        if (status == 0) {
            tokenStore.kickOff(id, jwtUtils.getAccessTtlSeconds()); // 禁用即踢下线
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ResetPasswordVO resetPassword(Long id) {
        mustExist(id);
        String newPassword = RandomUtil.randomString("abcdefghjkmnpqrstuvwxyz", 2)
                + RandomUtil.randomString("ABCDEFGHJKMNPQRSTUVWXYZ", 2)
                + RandomUtil.randomNumbers(4)
                + RandomUtil.randomString(2);
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, id)
                .set(SysUser::getPassword, passwordEncoder.encode(newPassword)));
        tokenStore.kickOff(id, jwtUtils.getAccessTtlSeconds());
        return new ResetPasswordVO(newPassword);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void assignRoles(Long id, AssignRolesDTO dto) {
        mustExist(id);
        List<SysRole> roles = mustExistRoles(dto.getRoleIds());
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, id));
        roles.forEach(r -> userRoleMapper.insert(new SysUserRole(id, r.getId())));
        permCacheService.evict(id); // 权限缓存失效，ph 随之变化 → 旧 token 下次请求 10011
    }

    private SysUser mustExist(Long id) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(ResultCode.PARAM_INVALID.getCode(), "用户不存在");
        }
        return user;
    }

    private List<SysRole> mustExistRoles(List<Long> roleIds) {
        List<SysRole> roles = roleIds == null || roleIds.isEmpty()
                ? Collections.emptyList() : roleMapper.selectBatchIds(roleIds);
        if (roles.size() != (roleIds == null ? 0 : roleIds.size())) {
            throw new BizException(ResultCode.PARAM_INVALID.getCode(), "存在无效的角色 id");
        }
        return roles;
    }

    private List<SysRole> rolesOf(Long userId) {
        List<SysUserRole> links = userRoleMapper.selectList(
                Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, userId));
        if (links.isEmpty()) {
            return Collections.emptyList();
        }
        return roleMapper.selectBatchIds(
                links.stream().map(SysUserRole::getRoleId).collect(Collectors.toList()));
    }

    /** 一页用户的角色批量查询：避免 N+1 */
    private Map<Long, List<SysRole>> batchRoles(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<SysUserRole> links = userRoleMapper.selectList(
                Wrappers.<SysUserRole>lambdaQuery().in(SysUserRole::getUserId, userIds));
        Set<Long> roleIds = links.stream().map(SysUserRole::getRoleId).collect(Collectors.toSet());
        if (roleIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, SysRole> roleMap = roleMapper.selectBatchIds(roleIds).stream()
                .collect(Collectors.toMap(SysRole::getId, r -> r));
        Map<Long, List<SysRole>> result = new HashMap<>();
        for (SysUserRole link : links) {
            SysRole role = roleMap.get(link.getRoleId());
            if (role != null) {
                result.computeIfAbsent(link.getUserId(), k -> new ArrayList<>()).add(role);
            }
        }
        return result;
    }

    private UserVO toVO(SysUser u, List<SysRole> roles) {
        UserVO vo = new UserVO();
        vo.setId(u.getId());
        vo.setUsername(u.getUsername());
        vo.setNickname(u.getNickname());
        vo.setPhone(u.getPhone());
        vo.setEmail(u.getEmail());
        vo.setStatus(u.getStatus());
        vo.setRoles(roles == null ? Collections.emptyList() : roles);
        vo.setLastLoginAt(u.getLastLoginAt());
        vo.setCreatedAt(u.getCreatedAt());
        return vo;
    }
}
