package com.user.biz.opt.service.impl;

import com.user.biz.opt.dto.OrderQueryDTO;
import com.user.biz.opt.entity.BizOrder;
import com.user.biz.opt.entity.BizOrderDetail;
import com.user.biz.opt.entity.BizUser;
import com.user.biz.opt.entity.OptLog;
import com.user.biz.opt.mapper.after.OrderDetailMapper;
import com.user.biz.opt.mapper.after.OrderMapperAfter;
import com.user.biz.opt.mapper.after.OptLogMapperAfter;
import com.user.biz.opt.mapper.after.StatMapper;
import com.user.biz.opt.mapper.after.UserMapperAfter;
import com.user.biz.opt.mapper.before.OrderMapperBefore;
import com.user.biz.opt.mapper.before.OptLogMapperBefore;
import com.user.biz.opt.mapper.before.UserMapperBefore;
import com.user.biz.opt.service.OrderQueryService;
import com.user.biz.opt.vo.OrderListVO;
import com.user.biz.opt.vo.OrderVO;
import com.user.common.result.PageResult;
import com.user.biz.opt.vo.StatVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrderQueryServiceImpl implements OrderQueryService {

    private final OrderMapperBefore orderBefore;
    private final OrderMapperAfter orderAfter;
    private final OptLogMapperBefore logBefore;
    private final OptLogMapperAfter logAfter;
    private final UserMapperBefore userBefore;
    private final UserMapperAfter userAfter;
    private final OrderDetailMapper detailMapper;
    private final StatMapper statMapper;

    @Override
    public PageResult<BizOrder> beforePage(OrderQueryDTO q) {
        int num = Math.max(q.getPageNum(), 1);
        int size = q.getPageSize(); // before：pageSize 不校验（当时的写法）
        int offset = (num - 1) * size;
        List<BizOrder> rows = orderBefore.pageTodo(q.getOrgId(), q.getStatus(), offset, size);
        return PageResult.of(rows, orderBefore.countTodo(q.getOrgId(), q.getStatus()), num, size);
    }

    @Override
    public PageResult<BizOrder> afterPage(OrderQueryDTO q) {
        int num = Math.max(q.getPageNum(), 1);
        int size = Math.min(Math.max(q.getPageSize(), 1), 100); // 防 pageSize=10000 拖垮 DB
        int offset = (num - 1) * size;
        List<BizOrder> rows = orderAfter.pageTodo(q.getOrgId(), q.getStatus(), offset, size);
        return PageResult.of(rows, orderAfter.countTodo(q.getOrgId(), q.getStatus()), num, size);
    }

    @Override
    public List<BizOrder> beforeList(int orgId, int status) {
        return orderBefore.beforeList(orgId, status);
    }

    @Override
    public List<OrderListVO> afterList(int orgId, int status) {
        return orderAfter.afterList(orgId, status);
    }

    @Override
    public BizOrderDetail detail(long orderId) {
        return detailMapper.selectByOrderId(orderId);
    }

    @Override
    public List<OptLog> beforeLogPage(int pageNum, int pageSize) {
        int offset = (Math.max(pageNum, 1) - 1) * pageSize;
        return logBefore.pageLimit(offset, pageSize);
    }

    @Override
    public List<OptLog> afterLogCursor(Long lastId, int size) {
        int n = Math.min(Math.max(size, 1), 100);
        return lastId == null ? logAfter.pageFirst(n) : logAfter.pageByCursor(lastId, n);
    }

    @Override
    public List<OptLog> afterLogDelayJoin(int pageNum, int pageSize) {
        int offset = (Math.max(pageNum, 1) - 1) * pageSize;
        return logAfter.pageDelayJoin(offset, pageSize);
    }

    @Override
    public BizUser beforeByPhone(Long phone) {
        return userBefore.findByPhone(phone);
    }

    @Override
    public BizUser afterByPhone(String phone) {
        String p = normalizePhone(phone);
        if (p == null) {
            return null;
        }
        return userAfter.findByPhone(p);
    }

    /** 入口规范化：去空格/横线/+86 前缀，不合法直接拒绝（脏输入不进 SQL） */
    @Override
    public String normalizePhone(String raw) {
        if (raw == null) {
            return null;
        }
        String p = raw.replaceAll("[\\s-]", "");
        if (p.startsWith("+86")) {
            p = p.substring(3);
        }
        return p.matches("^1[3-9]\\d{9}$") ? p : null;
    }

    @Override
    public List<BizOrder> beforeSearchByOr(int orgId, int status) {
        return orderBefore.searchByOr(orgId, status);
    }

    /** 两次独立查询 + 内存按 id 去重（LinkedHashMap 保持顺序） */
    @Override
    public List<OrderListVO> afterSearch(int orgId, int status, int limit) {
        int n = Math.min(Math.max(limit, 1), 500);
        List<OrderListVO> byOrg = orderAfter.listByOrg(orgId, n);
        List<OrderListVO> byStatus = orderAfter.listByStatusExcludeOrg(status, orgId, n);
        return java.util.stream.Stream.concat(byOrg.stream(), byStatus.stream())
                .collect(Collectors.collectingAndThen(
                        Collectors.toMap(OrderListVO::getId, v -> v, (a, b) -> a, LinkedHashMap::new),
                        m -> new ArrayList<>(m.values())));
    }

    /** 案例6 before：一页 N 条 → 1+N 次 SQL */
    @Override
    public List<OrderVO> beforePageWithUser(OrderQueryDTO q) {
        int offset = (Math.max(q.getPageNum(), 1) - 1) * q.getPageSize();
        List<BizOrder> orders = orderBefore.pageTodo(q.getOrgId(), q.getStatus(), offset, q.getPageSize());
        List<OrderVO> vos = new ArrayList<>(orders.size());
        for (BizOrder o : orders) {
            OrderVO vo = toVO(o);
            vo.setUsername(userBefore.selectNameById(o.getUserId())); // N 次单查
            vos.add(vo);
        }
        return vos;
    }

    /** 案例6 after：两次查询 + Map 装配（空集合必须短路，否则 IN () 语法错） */
    @Override
    public List<OrderVO> afterPageWithUser(OrderQueryDTO q) {
        int offset = (Math.max(q.getPageNum(), 1) - 1) * q.getPageSize();
        List<BizOrder> orders = orderAfter.page(q.getOrgId(), q.getStatus(), offset, q.getPageSize());
        if (orders.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> userIds = orders.stream().map(BizOrder::getUserId).collect(Collectors.toSet());
        Map<Long, String> nameMap = userAfter.selectNamesByIds(userIds).stream()
                .collect(Collectors.toMap(BizUser::getId, BizUser::getUsername));
        return orders.stream().map(o -> {
            OrderVO vo = toVO(o);
            vo.setUsername(nameMap.getOrDefault(o.getUserId(), "-"));
            return vo;
        }).collect(Collectors.toList());
    }

    @Override
    public List<Map<String, Object>> beforeStat(int orgId) {
        return orderBefore.countByStatus(orgId);
    }

    @Override
    public List<StatVO> afterStat(long orgId, LocalDate date) {
        return statMapper.listByDate(orgId, date);
    }

    @Override
    public Map<Integer, Integer> countByStatusRealtime(LocalDate date) {
        return toStatusMap(orderAfter.countByStatusOn(date));
    }

    @Override
    public Map<Integer, Integer> countByStatusFromStat(LocalDate date) {
        return toStatusMap(statMapper.mapByDate(date));
    }

    @Override
    public List<BizOrder> beforePageWithDetail(int orgId, int offset, int size) {
        return orderBefore.pageWithDetail(orgId, offset, size);
    }

    @Override
    public List<OrderListVO> afterPageThin(int orgId, int offset, int size) {
        return orderAfter.pageThin(orgId, offset, size);
    }

    private OrderVO toVO(BizOrder o) {
        OrderVO vo = new OrderVO();
        vo.setId(o.getId());
        vo.setOrderNo(o.getOrderNo());
        vo.setStatus(o.getStatus());
        vo.setUserId(o.getUserId());
        vo.setCreatedAt(o.getCreatedAt());
        return vo;
    }

    private Map<Integer, Integer> toStatusMap(List<Map<String, Object>> rows) {
        Map<Integer, Integer> map = new HashMap<>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                Object status = row.get("status");
                Object cnt = row.get("cnt");
                if (status != null && cnt != null) {
                    map.merge(((Number) status).intValue(), ((Number) cnt).intValue(), Integer::sum);
                }
            }
        }
        return map;
    }
}
