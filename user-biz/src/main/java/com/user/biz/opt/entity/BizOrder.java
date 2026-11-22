package com.user.biz.opt.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class BizOrder {

    private Long id;
    private String orderNo;
    private Long userId;
    private Integer orgId;
    /** 0待办 1办理中 2办结 9作废 */
    private Integer status;
    private String type;
    private String title;
    /** 大字段（案例8垂直拆分素材） */
    private String detail;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
