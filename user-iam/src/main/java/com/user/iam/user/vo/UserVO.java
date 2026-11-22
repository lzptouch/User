package com.user.iam.user.vo;

import com.user.common.entity.SysRole;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 用户视图：绝不包含 password */
@Data
public class UserVO {

    private Long id;
    private String username;
    private String nickname;
    /** 手机号：字段级权限（角色可配置是否脱敏；未配置则原样返回） */
    @com.user.common.mask.MaskField(table = "sys_user", column = "phone")
    private String phone;
    private String email;
    private Integer status;
    private List<SysRole> roles;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
}
