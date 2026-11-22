package com.user.biz.opt.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OrderVO {

    private Long id;
    private String orderNo;
    private Integer status;
    private Long userId;
    private String username;
    private LocalDateTime createdAt;
}
