package com.user.common.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_role")
public class SysRole {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String roleCode;

    private String roleName;

    private String remark;

    /** 数据范围（行级权限）：1全部 2本机构 3本机构及下级 4仅本人 5自定义 */
    private Integer dataScope;

    private LocalDateTime createdAt;
}
