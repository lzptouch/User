package com.user.biz.opt.util;

import lombok.Data;

@Data
public class ResultBean<T> {

    private int code;
    private String message;
    private T data;

    public static <T> ResultBean<T> ok(T data) {
        ResultBean<T> r = new ResultBean<>();
        r.code = 0;
        r.message = "ok";
        r.data = data;
        return r;
    }

    public static <T> ResultBean<T> fail(int code, String message) {
        ResultBean<T> r = new ResultBean<>();
        r.code = code;
        r.message = message;
        return r;
    }
}
