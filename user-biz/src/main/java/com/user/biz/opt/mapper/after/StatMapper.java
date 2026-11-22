package com.user.biz.opt.mapper.after;

import com.user.biz.opt.vo.StatVO;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface StatMapper {

    /** 案例7：同事务累加（ON DUPLICATE KEY UPDATE） */
    int incr(@Param("date") LocalDate date, @Param("orgId") long orgId,
             @Param("status") int status, @Param("delta") int delta);

    /** 大屏查询：只查汇总表 */
    List<StatVO> listByDate(@Param("orgId") long orgId, @Param("date") LocalDate date);

    /** 对账：读出某日汇总为 Map<status, cnt> */
    List<Map<String, Object>> mapByDate(@Param("date") LocalDate date);

    /** 对账兜底：以真值覆盖 */
    int overwrite(@Param("date") LocalDate date, @Param("orgId") long orgId,
                  @Param("status") int status, @Param("cnt") int cnt);
}
