package com.user.iam.user.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;

@Data
public class RoleSaveDTO {

    @NotBlank(message = "角色编码不能为空")
    @Pattern(regexp = "^ROLE_[A-Z_]+$", message = "形如 ROLE_ADMIN")
    private String roleCode;

    @NotBlank(message = "角色名称不能为空")
    private String roleName;

    private String remark;
}
