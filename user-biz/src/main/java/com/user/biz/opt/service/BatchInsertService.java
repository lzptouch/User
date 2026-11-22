package com.user.biz.opt.service;

import com.user.biz.opt.entity.BizOrder;

import java.sql.SQLException;
import java.util.List;

public interface BatchInsertService {

    /** 案例8 附：关自动提交 + addBatch + 每 batchSize 条 executeBatch + 一次 commit */
    long batchInsert(List<BizOrder> list, int batchSize) throws SQLException;
}
