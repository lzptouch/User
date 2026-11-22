package com.user.biz.opt.mapper.before;

import com.user.biz.opt.entity.BizOrder;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/**
 * 优化前 mapper：SQL 原样保留「当时的烂写法」，不再美化（优化的证据基线）。
 */
public interface OrderMapperBefore {

    /** 案例1：只有 idx_org_id 单列索引时的待办列表 */
    List<BizOrder> pageTodo(@Param("orgId") int orgId, @Param("status") int status,
                            @Param("offset") int offset, @Param("pageSize") int pageSize);

    long countTodo(@Param("orgId") int orgId, @Param("status") int status);

    /** 案例2：SELECT * 列表（detail 大字段也被带出） */
    List<BizOrder> beforeList(@Param("orgId") int orgId, @Param("status") int status);

    /** 案例5：OR 跨列检索 */
    List<BizOrder> searchByOr(@Param("orgId") int orgId, @Param("status") int status);

    /** 案例7：实时 GROUP BY 全表聚合 */
    List<Map<String, Object>> countByStatus(@Param("orgId") int orgId);

    /** 案例8：列表带出 detail 大字段 */
    List<BizOrder> pageWithDetail(@Param("orgId") int orgId,
                                  @Param("offset") int offset, @Param("size") int size);
}
