package com.user.biz.opt.mapper.after;

import com.user.biz.opt.entity.BizOrder;
import com.user.biz.opt.vo.OrderListVO;
import com.user.biz.opt.vo.OrderVO;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 优化后 mapper。
 */
public interface OrderMapperAfter {

    /** 案例1：SQL 文本与 before 相同，靠 idx_org_status_time 改变执行计划 */
    List<BizOrder> pageTodo(@Param("orgId") int orgId, @Param("status") int status,
                            @Param("offset") int offset, @Param("pageSize") int pageSize);

    long countTodo(@Param("orgId") int orgId, @Param("status") int status);

    /** 案例2：只查索引覆盖的列（Using index，不回表） */
    List<OrderListVO> afterList(@Param("orgId") int orgId, @Param("status") int status);

    /** 详情按主键单查（聚簇索引 1ms） */
    BizOrder selectById(@Param("id") Long id);

    /** 案例5：拆分后的两个独立分支 */
    List<OrderListVO> listByOrg(@Param("orgId") int orgId, @Param("limit") int limit);

    List<OrderListVO> listByStatusExcludeOrg(@Param("status") int status,
                                             @Param("orgId") int orgId, @Param("limit") int limit);

    /** 案例6 方案A：分页（同案例1索引） */
    List<BizOrder> page(@Param("orgId") int orgId, @Param("status") int status,
                        @Param("offset") int offset, @Param("size") int size);

    /** 案例6 方案B：JOIN 一次查回 */
    List<OrderVO> pageWithUser(@Param("orgId") int orgId, @Param("status") int status,
                               @Param("offset") int offset, @Param("size") int size);

    /** 案例7：CAS 状态流转（防并发重复流转） */
    int updateStatusCas(@Param("id") Long id, @Param("fromStatus") int fromStatus,
                        @Param("toStatus") int toStatus);

    /** 案例7 对账：按日全量重算（真值） */
    List<Map<String, Object>> countByStatusOn(@Param("date") LocalDate date);

    /** 案例8：瘦身后的列表（不带 detail） */
    List<OrderListVO> pageThin(@Param("orgId") int orgId,
                               @Param("offset") int offset, @Param("size") int size);
}
