package com.user.iam.user.dto;

import lombok.Data;

@Data
public class UserQueryDTO {

    private Integer pageNum = 1;

    private Integer pageSize = 10;

    /** 用户名/昵称/手机号模糊 */
    private String keyword;

    /** 1启用 0禁用，null 全部 */
    private Integer status;
}
