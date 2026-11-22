package com.user.common.datascope;

import lombok.extern.slf4j.Slf4j;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.Parenthesis;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.select.SelectBody;
import net.sf.jsqlparser.statement.select.SetOperationList;

import java.util.Locale;

/**
 * 数据权限 SQL 改写（把行级过滤条件追加到最外层 WHERE）。
 *
 * <p><b>为什么用 JSqlParser 而不是字符串拼接</b>：字符串拼接在「FROM + JOIN 派生表」这类
 * SQL 上会把 WHERE 插到 JOIN 之前，拼出非法 SQL（实测踩过：
 * {@code SELECT l.* FROM opt_log l JOIN (...) t ON l.id = t.id} → 语法错误）。
 * 用解析器改写能正确处理 JOIN、子查询、UNION、别名，失败时安全跳过（不生成非法 SQL）。</p>
 */
@Slf4j
public final class ScopeSqlRewriter {

    private ScopeSqlRewriter() {
    }

    /**
     * 在最外层 WHERE 追加条件（已存在 WHERE → AND 追加；无 WHERE → 新建）。
     *
     * @param sql      原 SQL
     * @param condition 过滤条件，如 {@code user_id = 3 AND org_id = 12}
     * @return 改写后的 SQL；无法安全改写时返回原 SQL
     */
    public static String appendCondition(String sql, String condition) {
        if (sql == null || condition == null || condition.trim().isEmpty()) {
            return sql;
        }
        String lower = sql.trim().toLowerCase(Locale.ROOT);
        if (!lower.startsWith("select")) {
            return sql;
        }
        try {
            Statement stmt = CCJSqlParserUtil.parse(sql);
            if (!(stmt instanceof Select)) {
                return sql;
            }
            Select select = (Select) stmt;
            SelectBody body = select.getSelectBody();
            if (body instanceof SetOperationList) {
                // UNION / UNION ALL：逐个 SELECT 处理（数据权限不能只管一半）
                SetOperationList ops = (SetOperationList) body;
                for (int i = 0; i < ops.getSelects().size(); i++) {
                    SelectBody part = ops.getSelects().get(i);
                    if (!(part instanceof PlainSelect)) {
                        return sql;
                    }
                    if (!appendToPlain((PlainSelect) part, condition)) {
                        return sql;
                    }
                }
                return select.toString();
            }
            if (!(body instanceof PlainSelect)) {
                return sql;
            }
            if (!appendToPlain((PlainSelect) body, condition)) {
                return sql;
            }
            return select.toString();
        } catch (Exception e) {
            // 解析失败 → 不改写（宁可不过滤，也不要生成非法 SQL 把接口打成 500）
            log.warn("[DataScope] SQL 解析失败，跳过改写: {} ({})", sql, e.getMessage());
            return sql;
        }
    }

    private static boolean appendToPlain(PlainSelect plain, String condition) throws Exception {
        Expression cond = CCJSqlParserUtil.parseCondExpression(condition);
        Expression existing = plain.getWhere();          // JSqlParser 4.4：getWhere() 直接返回 Expression
        if (existing == null) {
            plain.setWhere(cond);
        } else {
            // 已有条件 → AND 追加（括号包裹，避免 OR 优先级问题）
            plain.setWhere(new AndExpression(new Parenthesis(existing), cond));
        }
        return true;
    }
}
