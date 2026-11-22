package com.user.biz.opt.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OptLog {

    private Long id;
    private Long userId;
    private String module;
    private String action;
    private LocalDateTime createdAt;
}
