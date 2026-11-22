package com.user.biz.opt.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 列表页 VO：字段与覆盖索引列严格对齐（案例2） */
@Data
public class OrderListVO {

    private Long id;
    private String orderNo;
    private Integer status;
    private LocalDateTime createdAt;
}
