package com.user.iam.user.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;

@Data
public class PermissionSaveDTO {

    @NotBlank(message = "权限编码不能为空")
    @Pattern(regexp = "^[a-z]+(:[a-z]+)+$", message = "形如 user:manage")
    private String permCode;

    @NotBlank(message = "权限名称不能为空")
    private String permName;

    @NotBlank(message = "所属模块不能为空")
    private String module;
}
