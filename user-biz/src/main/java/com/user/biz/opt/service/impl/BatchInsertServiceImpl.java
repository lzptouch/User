package com.user.biz.opt.service.impl;

import com.user.biz.opt.entity.BizOrder;
import com.user.biz.opt.service.BatchInsertService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 批插优化三要素：rewriteBatchedStatements=true（URL）+ addBatch/executeBatch + 分批 commit。
 * 没有 URL 参数时驱动仍逐条发送——最常被忽略的一点。
 */
@Service
@RequiredArgsConstructor
public class BatchInsertServiceImpl implements BatchInsertService {

    private static final String INSERT_SQL =
            "INSERT INTO biz_order(order_no, user_id, org_id, status, type, title, detail, created_at, updated_at) " +
            "VALUES (?,?,?,?,?,?,?,?,?)";

    private final DataSource dataSource;

    @Override
    public long batchInsert(List<BizOrder> list, int batchSize) throws SQLException {
        long start = System.currentTimeMillis();
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(INSERT_SQL)) {
                int i = 0;
                for (BizOrder o : list) {
                    ps.setString(1, o.getOrderNo());
                    ps.setLong(2, o.getUserId());
                    ps.setInt(3, o.getOrgId());
                    ps.setInt(4, o.getStatus());
                    ps.setString(5, o.getType());
                    ps.setString(6, o.getTitle());
                    ps.setString(7, o.getDetail());
                    Timestamp now = Timestamp.valueOf(o.getCreatedAt() == null ? LocalDateTime.now() : o.getCreatedAt());
                    ps.setTimestamp(8, now);
                    ps.setTimestamp(9, now);
                    ps.addBatch();
                    if (++i % batchSize == 0) {
                        ps.executeBatch();
                        ps.clearBatch();
                    }
                }
                ps.executeBatch();
                conn.commit(); // 失败整体回滚，不留半截数据
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
        return System.currentTimeMillis() - start;
    }
}
