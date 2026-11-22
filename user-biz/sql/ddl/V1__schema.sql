-- V1__schema.sql 基线表结构：还原"优化前"的真实形态（只留差索引，好索引由 V2 案例脚本添加）
-- 关键：docker-entrypoint 的 mysql 客户端默认可能是 latin1（本机实测），中文必须显式声明连接字符集。
SET NAMES utf8mb4;
CREATE TABLE IF NOT EXISTS biz_order (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_no   VARCHAR(32) NOT NULL,
  user_id    BIGINT NOT NULL,
  org_id     INT NOT NULL COMMENT '办理机构（60个，低区分度）',
  status     TINYINT NOT NULL COMMENT '0待办 1办理中 2办结 9作废',
  type       VARCHAR(16) NOT NULL,
  title      VARCHAR(255),
  detail     TEXT COMMENT '大字段（案例8垂直拆分素材）',
  created_at DATETIME NOT NULL,
  updated_at DATETIME NOT NULL,
  KEY idx_org_id (org_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='业务工单';

CREATE TABLE IF NOT EXISTS sys_user (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  username   VARCHAR(32) NOT NULL,
  phone      VARCHAR(20) DEFAULT NULL,
  org_id     INT DEFAULT NULL,
  created_at DATETIME NOT NULL,
  UNIQUE KEY uk_username (username),
  UNIQUE KEY uk_phone (phone),
  KEY idx_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户';

CREATE TABLE IF NOT EXISTS opt_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id    BIGINT DEFAULT NULL,
  module     VARCHAR(32) DEFAULT NULL,
  action     VARCHAR(32) DEFAULT NULL,
  created_at DATETIME NOT NULL,
  KEY idx_time (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作日志';

-- 案例7：汇总表（初始为空，由状态流转同事务累加）
CREATE TABLE IF NOT EXISTS biz_order_stat (
  stat_date DATE NOT NULL,
  org_id    INT NOT NULL,
  status    TINYINT NOT NULL,
  cnt       INT NOT NULL DEFAULT 0,
  PRIMARY KEY (stat_date, org_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工单状态日汇总';

-- 案例8：垂直拆分目标表（与主表 1:1，共用主键）
CREATE TABLE IF NOT EXISTS biz_order_detail (
  order_id BIGINT PRIMARY KEY,
  detail   TEXT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工单详情（垂直拆分）';
