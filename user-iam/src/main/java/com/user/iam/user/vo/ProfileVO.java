package com.user.iam.user.vo;

import com.user.common.entity.SysUser;
import lombok.Data;

import java.util.List;

@Data
public class ProfileVO {

    private SysUser user;
    private List<String> roles;
    private List<String> perms;
}
