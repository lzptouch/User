-- V1__init.sql 用户中心基线表结构（utf8mb4 / InnoDB）
-- 关键：docker-entrypoint 用 mysql 客户端执行本文件，其默认字符集可能是 latin1（本机实测），
-- 必须显式 SET NAMES，否则中文会被当作 latin1 写入造成双重编码（历史上 sys_role 中过招）。
SET NAMES utf8mb4;
CREATE TABLE IF NOT EXISTS sys_user (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  username      VARCHAR(32)  NOT NULL COMMENT '登录名',
  password      VARCHAR(100) NOT NULL COMMENT 'BCrypt 密文',
  nickname      VARCHAR(32)  DEFAULT NULL,
  email         VARCHAR(64)  DEFAULT NULL,
  phone         VARCHAR(20)  DEFAULT NULL,
  status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0禁用',
  last_login_at DATETIME     DEFAULT NULL,
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_username (username),
  KEY idx_status_created (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表';

CREATE TABLE IF NOT EXISTS sys_role (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  role_code  VARCHAR(32) NOT NULL COMMENT '角色编码，如 ROLE_ADMIN',
  role_name  VARCHAR(32) NOT NULL,
  remark     VARCHAR(255) DEFAULT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_role_code (role_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色表';

CREATE TABLE IF NOT EXISTS sys_permission (
  id        BIGINT PRIMARY KEY AUTO_INCREMENT,
  perm_code VARCHAR(64) NOT NULL COMMENT '权限编码，如 user:manage',
  perm_name VARCHAR(64) NOT NULL,
  module    VARCHAR(32) NOT NULL COMMENT '所属模块',
  UNIQUE KEY uk_perm_code (perm_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='权限点表';

CREATE TABLE IF NOT EXISTS sys_user_role (
  user_id BIGINT NOT NULL,
  role_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, role_id),
  KEY idx_role_user (role_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户-角色';

CREATE TABLE IF NOT EXISTS sys_role_permission (
  role_id BIGINT NOT NULL,
  perm_id BIGINT NOT NULL,
  PRIMARY KEY (role_id, perm_id),
  KEY idx_perm_role (perm_id, role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色-权限';

CREATE TABLE IF NOT EXISTS sys_login_log (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id    BIGINT DEFAULT NULL,
  username   VARCHAR(32) NOT NULL,
  ip         VARCHAR(45) DEFAULT NULL,
  success    TINYINT NOT NULL,
  message    VARCHAR(255) DEFAULT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_user_time (user_id, created_at),
  KEY idx_username_time (username, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='登录日志';
