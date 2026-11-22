package com.user.iam.user.dto;

import lombok.Data;

import java.util.List;

@Data
public class BindPermsDTO {

    /** 允许清空（传空数组） */
    private List<Long> permIds;
}
