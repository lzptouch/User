package com.user.biz.opt.mapper.before;

import com.user.biz.opt.entity.BizUser;
import org.apache.ibatis.annotations.Param;

public interface UserMapperBefore {

    /** 案例4：Long 类型绑定 → VARCHAR 列隐式转换 → 索引失效全表扫 */
    BizUser findByPhone(@Param("phone") Long phone);

    /** 案例6：循环单查（N+1 的 N） */
    String selectNameById(@Param("id") Long id);
}
