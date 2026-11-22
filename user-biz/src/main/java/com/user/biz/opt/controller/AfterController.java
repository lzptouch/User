package com.user.biz.opt.controller;

import com.user.biz.opt.dto.OrderQueryDTO;
import com.user.biz.opt.service.BatchInsertService;
import com.user.biz.opt.service.OrderQueryService;
import com.user.biz.opt.service.StatService;
import com.user.biz.opt.util.ResultBean;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

import static org.springframework.format.annotation.DateTimeFormat.ISO.DATE;

/**
 * 优化后接口：/api/after/**
 */
@RestController
@RequestMapping("/after")
@RequiredArgsConstructor
public class AfterController {

    private final OrderQueryService service;
    private final StatService statService;
    private final BatchInsertService batchInsertService;

    @GetMapping("/health")
    public ResultBean<String> health() {
        return ResultBean.ok("UP");
    }

    /** 案例1：待办列表（同 SQL + 联合索引 + 参数夹紧） */
    @GetMapping("/order/page")
    public ResultBean<?> orderPage(OrderQueryDTO q) {
        return ResultBean.ok(service.afterPage(q));
    }

    /** 案例2：覆盖索引列表 */
    @GetMapping("/order/list")
    public ResultBean<?> orderList(@RequestParam Integer orgId, @RequestParam Integer status) {
        return ResultBean.ok(service.afterList(orgId, status));
    }

    /** 案例2/8：详情按需按主键单查 */
    @GetMapping("/order/{id}")
    public ResultBean<?> detail(@PathVariable Long id) {
        return ResultBean.ok(service.detail(id));
    }

    /** 案例3：深分页——游标优先，跳页走延迟关联，超阈值强制降级为游标 */
    @GetMapping("/log/page")
    public ResultBean<?> logPage(@RequestParam(required = false) Long lastId,
                                 @RequestParam(defaultValue = "1") int pageNum,
                                 @RequestParam(defaultValue = "20") int pageSize) {
        if (lastId != null || pageNum > 500) {
            return ResultBean.ok(service.afterLogCursor(lastId, pageSize));
        }
        return ResultBean.ok(service.afterLogDelayJoin(pageNum, pageSize));
    }

    /** 案例4：String 类型 + 入口规范化 */
    @GetMapping("/user/by-phone")
    public ResultBean<?> byPhone(@RequestParam String phone) {
        String normalized = service.normalizePhone(phone);
        if (normalized == null) {
            return ResultBean.fail(20001, "手机号格式不正确");
        }
        return ResultBean.ok(service.afterByPhone(normalized));
    }

    /** 案例5：双分支合并检索 */
    @GetMapping("/order/search")
    public ResultBean<?> search(@RequestParam Integer orgId, @RequestParam Integer status,
                                @RequestParam(defaultValue = "200") int limit) {
        return ResultBean.ok(service.afterSearch(orgId, status, limit));
    }

    /** 案例6：IN 批量装配 */
    @GetMapping("/order/page-with-user")
    public ResultBean<?> pageWithUser(OrderQueryDTO q) {
        return ResultBean.ok(service.afterPageWithUser(q));
    }

    /** 案例7：状态统计（查汇总表） */
    @GetMapping("/stat")
    public ResultBean<?> stat(@RequestParam Long orgId,
                              @RequestParam(required = false)
                              @DateTimeFormat(iso = DATE) LocalDate date) {
        return ResultBean.ok(service.afterStat(orgId, date == null ? LocalDate.now() : date));
    }

    /** 案例7 写路径：CAS 状态流转 + 同事务累加 */
    @PostMapping("/order/{id}/status")
    public ResultBean<Void> changeStatus(@PathVariable Long id,
                                         @RequestParam Long orgId,
                                         @RequestParam Integer from,
                                         @RequestParam Integer to) {
        try {
            statService.changeStatus(id, orgId, from, to);
            return ResultBean.ok(null);
        } catch (IllegalStateException e) {
            return ResultBean.fail(409, e.getMessage());
        }
    }

    /** 案例8：瘦身列表 */
    @GetMapping("/order/page-thin")
    public ResultBean<?> pageThin(@RequestParam Integer orgId,
                                  @RequestParam(defaultValue = "0") int offset,
                                  @RequestParam(defaultValue = "20") int size) {
        return ResultBean.ok(service.afterPageThin(orgId, offset, size));
    }
}
