package com.user.biz.opt.service;

import com.user.biz.opt.dto.OrderQueryDTO;
import com.user.biz.opt.entity.BizOrder;
import com.user.biz.opt.entity.BizOrderDetail;
import com.user.biz.opt.entity.BizUser;
import com.user.biz.opt.entity.OptLog;
import com.user.biz.opt.vo.OrderListVO;
import com.user.biz.opt.vo.OrderVO;
import com.user.common.result.PageResult;
import com.user.biz.opt.vo.StatVO;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface OrderQueryService {

    /** 案例1：联合索引（before/after 同 SQL，索引不同） */
    PageResult<BizOrder> beforePage(OrderQueryDTO q);

    PageResult<BizOrder> afterPage(OrderQueryDTO q);

    /** 案例2：SELECT * → 覆盖索引 VO */
    List<BizOrder> beforeList(int orgId, int status);

    List<OrderListVO> afterList(int orgId, int status);

    BizOrderDetail detail(long orderId);

    /** 案例3：深分页 */
    List<OptLog> beforeLogPage(int pageNum, int pageSize);

    List<OptLog> afterLogCursor(Long lastId, int size);

    List<OptLog> afterLogDelayJoin(int pageNum, int pageSize);

    /** 案例4：隐式转换 */
    BizUser beforeByPhone(Long phone);

    BizUser afterByPhone(String phone);

    String normalizePhone(String raw);

    /** 案例5：OR → 双分支合并 */
    List<BizOrder> beforeSearchByOr(int orgId, int status);

    List<OrderListVO> afterSearch(int orgId, int status, int limit);

    /** 案例6：N+1 → IN 批量装配 */
    List<OrderVO> beforePageWithUser(OrderQueryDTO q);

    List<OrderVO> afterPageWithUser(OrderQueryDTO q);

    /** 案例7：实时聚合 → 汇总表 */
    List<Map<String, Object>> beforeStat(int orgId);

    List<StatVO> afterStat(long orgId, LocalDate date);

    Map<Integer, Integer> countByStatusRealtime(LocalDate date);

    Map<Integer, Integer> countByStatusFromStat(LocalDate date);

    /** 案例8：垂直拆分 */
    List<BizOrder> beforePageWithDetail(int orgId, int offset, int size);

    List<OrderListVO> afterPageThin(int orgId, int offset, int size);
}
