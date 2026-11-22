package com.user.biz;

import com.user.biz.opt.dto.OrderQueryDTO;
import com.user.biz.opt.entity.BizOrder;
import com.user.biz.opt.entity.OptLog;
import com.user.biz.opt.service.OrderQueryService;
import com.user.biz.opt.service.StatService;
import com.user.biz.opt.vo.OrderVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 结果一致性回归（最重要的一条测试）：
 * 优化前 / 优化后两套实现，必须返回<b>完全相同</b>的结果集。
 *
 * <p>价值：优化最容易犯的错不是「没变快」，而是「悄悄变了语义」（少一列、排序不稳、NULL 变 0）。</p>
 *
 * <p>需要本地 MySQL（默认 localhost:3308 / user_opt）有造数数据；无库时用例会失败并提示造数。</p>
 */
@SpringBootTest
class OrderConsistencyTest {

    @Autowired
    OrderQueryService service;

    @Autowired
    StatService statService;

    @Autowired
    JdbcTemplate jdbc;

    private OrderQueryDTO dto(int orgId, int status, int pageNum, int pageSize) {
        OrderQueryDTO d = new OrderQueryDTO();
        d.setOrgId(orgId);
        d.setStatus(status);
        d.setPageNum(pageNum);
        d.setPageSize(pageSize);
        return d;
    }

    private List<Long> idsOf(List<?> rows) {
        return rows.stream().map(r -> {
            Object id = r instanceof BizOrder ? ((BizOrder) r).getId() : ((OrderVO) r).getId();
            return ((Number) id).longValue();
        }).collect(Collectors.toList());
    }

    /** PageResult 取记录列表 */
    private List<Long> idsOf(com.user.common.result.PageResult<BizOrder> page) {
        return page.getRecords().stream().map(BizOrder::getId).collect(Collectors.toList());
    }

    @Test
    @DisplayName("案例1/2：分页列表语义一致（同 orgId+status，前 N 条 id 序列相同）")
    void 案例1_2_分页结果一致() {
        for (int orgId = 1; orgId <= 5; orgId++) {
            List<Long> before = idsOf(service.beforePage(dto(orgId, 0, 1, 20)));
            List<Long> after = idsOf(service.afterPage(dto(orgId, 0, 1, 20)));
            assertEquals(before, after, "orgId=" + orgId + " 优化前后分页结果不一致");
        }
    }

    @Test
    @DisplayName("案例3：延迟关联分页与 offset 分页结果一致（前 3 页）")
    void 案例3_延迟关联与offset一致() {
        for (int page = 1; page <= 3; page++) {
            List<Long> before = idsOf(service.beforeLogPage(page, 20));
            List<Long> after = idsOf(service.afterLogDelayJoin(page, 20));
            assertEquals(before, after, "page=" + page + " 延迟关联与 offset 分页结果不一致");
        }
    }

    @Test
    @DisplayName("案例4：手机号查询（String 对齐）结果一致")
    void 案例4_手机号查询一致() {
        String phone = jdbc.queryForList("SELECT phone FROM sys_user WHERE phone IS NOT NULL LIMIT 1",
                String.class).get(0);
        com.user.biz.opt.entity.BizUser b = service.beforeByPhone(Long.valueOf(phone));
        com.user.biz.opt.entity.BizUser a = service.afterByPhone(phone);
        assertEquals(b.getId(), a.getId(), "手机号查询结果不一致（隐式类型转换修复前后）");
        assertEquals(b.getUsername(), a.getUsername(), "手机号查询用户名不一致");
    }

    @Test
    @DisplayName("案例6：N+1 与 IN 批量装配的 id/username 逐条相等")
    void 案例6_用户姓名装配一致() {
        List<OrderVO> before = service.beforePageWithUser(dto(12, 0, 1, 50));
        List<OrderVO> after = service.afterPageWithUser(dto(12, 0, 1, 50));
        assertEquals(before.size(), after.size(), "N+1 与 IN 批量装配条数不一致");
        for (int i = 0; i < before.size(); i++) {
            assertEquals(before.get(i).getId(), after.get(i).getId());
            assertEquals(before.get(i).getUsername(), after.get(i).getUsername());
        }
    }

    @Test
    @DisplayName("案例7：状态流转汇总增量正确，重复流转被 CAS 拦截且不重复累加")
    void 案例7_状态流转汇总正确() {
        LocalDate today = LocalDate.now();
        int fromBefore = cntOf(jdbc, today, 12, 0);
        int toBefore = cntOf(jdbc, today, 12, 1);

        Long orderId = jdbc.queryForList(
                "SELECT id FROM biz_order WHERE org_id = 12 AND status = 0 LIMIT 1", Long.class).get(0);
        // 还原为待办状态，保证用例可重复执行
        jdbc.update("UPDATE biz_order SET status = 0 WHERE id = ?", orderId);
        statService.changeStatus(orderId, 12L, 0, 1);

        assertEquals(toBefore + 1, cntOf(jdbc, today, 12, 1), "流转后目标状态汇总未 +1");
        assertEquals(fromBefore - 1, cntOf(jdbc, today, 12, 0), "流转后来源状态汇总未 -1");

        // 重复流转：CAS 拦截，汇总不得重复累加
        try {
            statService.changeStatus(orderId, 12L, 0, 1);
        } catch (Exception ignored) {
            // 预期抛异常（状态已变更）
        }
        assertEquals(toBefore + 1, cntOf(jdbc, today, 12, 1), "汇总被重复累加（CAS 未生效）");
    }

    private int cntOf(JdbcTemplate jdbc, LocalDate date, int orgId, int status) {
        List<Integer> list = jdbc.queryForList(
                "SELECT cnt FROM biz_order_stat WHERE stat_date = ? AND org_id = ? AND status = ?",
                Integer.class, date, orgId, status);
        return list.isEmpty() ? 0 : list.get(0);
    }
}
