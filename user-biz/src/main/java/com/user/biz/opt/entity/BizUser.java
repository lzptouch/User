package com.user.biz.opt.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class BizUser {

    private Long id;
    private String username;
    private String phone;
    private Integer orgId;
    private LocalDateTime createdAt;
}
