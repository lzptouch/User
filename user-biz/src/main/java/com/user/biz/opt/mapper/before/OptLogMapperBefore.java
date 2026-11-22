package com.user.biz.opt.mapper.before;

import com.user.biz.opt.entity.OptLog;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface OptLogMapperBefore {

    /** 案例3：深分页 LIMIT offset,size（offset 到 400 万级） */
    List<OptLog> pageLimit(@Param("offset") int offset, @Param("size") int size);
}
