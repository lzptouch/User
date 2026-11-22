package com.user.iam.user.dto;

import lombok.Data;

import javax.validation.constraints.NotEmpty;
import java.util.List;

@Data
public class AssignRolesDTO {

    @NotEmpty(message = "至少分配一个角色")
    private List<Long> roleIds;
}
