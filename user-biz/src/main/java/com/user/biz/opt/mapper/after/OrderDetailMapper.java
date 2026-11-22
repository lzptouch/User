package com.user.biz.opt.mapper.after;

import com.user.biz.opt.entity.BizOrderDetail;
import org.apache.ibatis.annotations.Param;

public interface OrderDetailMapper {

    /** 案例8：详情按需单查 */
    BizOrderDetail selectByOrderId(@Param("orderId") long orderId);
}
