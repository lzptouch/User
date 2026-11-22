package com.user.biz.opt.controller;

import com.user.biz.opt.dto.OrderQueryDTO;
import com.user.biz.opt.service.OrderQueryService;
import com.user.biz.opt.util.ResultBean;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 优化前接口：/api/before/**（烂实现原样保留，作为对照组）
 */
@RestController
@RequestMapping("/before")
@RequiredArgsConstructor
public class BeforeController {

    private final OrderQueryService service;

    /** 案例1：待办列表 */
    @GetMapping("/order/page")
    public ResultBean<?> orderPage(OrderQueryDTO q) {
        return ResultBean.ok(service.beforePage(q));
    }

    /** 案例2：列表 SELECT * */
    @GetMapping("/order/list")
    public ResultBean<?> orderList(@RequestParam Integer orgId, @RequestParam Integer status) {
        return ResultBean.ok(service.beforeList(orgId, status));
    }

    /** 案例3：深分页 */
    @GetMapping("/log/page")
    public ResultBean<?> logPage(@RequestParam(defaultValue = "1") int pageNum,
                                 @RequestParam(defaultValue = "20") int pageSize) {
        return ResultBean.ok(service.beforeLogPage(pageNum, pageSize));
    }

    /** 案例4：Long 类型手机号（隐式转换） */
    @GetMapping("/user/by-phone")
    public ResultBean<?> byPhone(@RequestParam Long phone) {
        return ResultBean.ok(service.beforeByPhone(phone));
    }

    /** 案例5：OR 检索 */
    @GetMapping("/order/search")
    public ResultBean<?> search(@RequestParam Integer orgId, @RequestParam Integer status) {
        return ResultBean.ok(service.beforeSearchByOr(orgId, status));
    }

    /** 案例6：列表带用户姓名（N+1） */
    @GetMapping("/order/page-with-user")
    public ResultBean<?> pageWithUser(OrderQueryDTO q) {
        return ResultBean.ok(service.beforePageWithUser(q));
    }

    /** 案例7：状态统计（实时全表聚合） */
    @GetMapping("/stat")
    public ResultBean<List<Map<String, Object>>> stat(@RequestParam Integer orgId) {
        return ResultBean.ok(service.beforeStat(orgId));
    }

    /** 案例8：列表带大字段 */
    @GetMapping("/order/page-with-detail")
    public ResultBean<?> pageWithDetail(@RequestParam Integer orgId,
                                        @RequestParam(defaultValue = "0") int offset,
                                        @RequestParam(defaultValue = "20") int size) {
        return ResultBean.ok(service.beforePageWithDetail(orgId, offset, size));
    }
}
