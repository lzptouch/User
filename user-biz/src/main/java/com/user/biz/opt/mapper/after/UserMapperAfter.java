package com.user.biz.opt.mapper.after;

import com.user.biz.opt.entity.BizUser;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

public interface UserMapperAfter {

    /** 案例4：类型对齐 String→VARCHAR，idx_phone 可用 */
    BizUser findByPhone(@Param("phone") String phone);

    /** 案例6 方案A：IN 批量查名（替代循环单查） */
    List<BizUser> selectNamesByIds(@Param("ids") Collection<Long> ids);
}
