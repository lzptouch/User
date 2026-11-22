package com.user.biz.opt.entity;

import lombok.Data;

import java.time.LocalDate;

@Data
public class BizOrderStat {

    private LocalDate statDate;
    private Integer orgId;
    private Integer status;
    private Integer cnt;
}
