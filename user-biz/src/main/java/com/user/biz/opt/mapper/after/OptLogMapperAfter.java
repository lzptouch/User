package com.user.biz.opt.mapper.after;

import com.user.biz.opt.entity.OptLog;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface OptLogMapperAfter {

    /** 案例3 方案A：首页（无游标时） */
    List<OptLog> pageFirst(@Param("size") int size);

    /** 案例3 方案A：游标分页（与 offset 无关，O(size)） */
    List<OptLog> pageByCursor(@Param("lastId") long lastId, @Param("size") int size);

    /** 案例3 方案B：延迟关联跳页（子查询只扫索引，回表仅 size 行） */
    List<OptLog> pageDelayJoin(@Param("offset") int offset, @Param("size") int size);
}
