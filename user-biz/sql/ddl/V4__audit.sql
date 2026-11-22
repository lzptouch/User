-- biz 库：数据访问审计表（记录「谁在什么时候看了哪个机构的哪些表」）
-- 用途：数据权限可审计（越权访问能追溯）+ 高并发下异步落库不阻塞业务线程
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS biz_audit_log (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id     BIGINT      DEFAULT NULL COMMENT '调用方用户（网关注入 X-User-Id）',
  username    VARCHAR(64) DEFAULT NULL COMMENT '调用方账号（脱敏后）',
  scope_code  TINYINT     DEFAULT NULL COMMENT '本次生效的数据范围 1全部 2本机构 3本机构及下级 4仅本人 5自定义',
  scope_orgs  VARCHAR(255) DEFAULT NULL COMMENT '可见机构列表（截断）',
  table_code  VARCHAR(64) NOT NULL COMMENT '被访问的业务表',
  action      VARCHAR(32) NOT NULL COMMENT 'SELECT',
  row_count   INT         DEFAULT NULL COMMENT '影响/返回行数（尽力而为）',
  cost_ms     INT         DEFAULT NULL COMMENT '耗时(ms)',
  created_at  DATETIME(3) NOT NULL,
  KEY idx_user (user_id),
  KEY idx_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='数据访问审计';
