package com.user.biz.opt.dto;

import lombok.Data;

@Data
public class OrderQueryDTO {

    private Integer orgId;
    private Integer status;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
    /** 检索上限（案例5） */
    private Integer limit = 200;
}
