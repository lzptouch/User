package com.user.biz.opt.entity;

import lombok.Data;

/** 案例8垂直拆分后的详情表（与主表 1:1，共用主键） */
@Data
public class BizOrderDetail {

    private Long orderId;
    private String detail;
}
