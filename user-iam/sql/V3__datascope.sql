-- V3__datascope.sql 数据权限（行级 + 字段级）与机构树
-- 关键：docker-entrypoint 的 mysql 客户端默认可能是 latin1，必须显式声明连接字符集，否则中文双重编码。
SET NAMES utf8mb4;

-- ① 用户所属机构（数据权限的默认维度）
ALTER TABLE sys_user ADD COLUMN org_id INT DEFAULT NULL COMMENT '所属机构';

-- ② 角色上的数据范围：1全部 2本机构 3本机构及下级 4仅本人 5自定义
ALTER TABLE sys_role ADD COLUMN data_scope TINYINT NOT NULL DEFAULT 4 COMMENT '数据范围';

-- ③ 自定义机构范围（data_scope=5 时生效）
CREATE TABLE IF NOT EXISTS sys_role_data_scope (
  role_id BIGINT NOT NULL,
  org_id  INT    NOT NULL,
  PRIMARY KEY (role_id, org_id),
  KEY idx_org (org_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色自定义数据范围';

-- ④ 字段级脱敏策略：1全脱敏 2手机号 3姓名 4金额隐藏
CREATE TABLE IF NOT EXISTS sys_field_permission (
  role_id     BIGINT      NOT NULL,
  table_code  VARCHAR(64) NOT NULL COMMENT '如 biz_order',
  column_code VARCHAR(64) NOT NULL COMMENT '如 phone',
  mask_type   TINYINT     NOT NULL COMMENT '1全脱敏 2手机号 3姓名 4金额',
  PRIMARY KEY (role_id, table_code, column_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='字段级权限';

-- ⑤ 机构树（数据权限维度来源）
CREATE TABLE IF NOT EXISTS sys_org (
  id        INT PRIMARY KEY,
  org_code  VARCHAR(32) NOT NULL,
  org_name  VARCHAR(64) NOT NULL,
  parent_id INT DEFAULT NULL,
  level     TINYINT NOT NULL DEFAULT 1,
  KEY idx_parent (parent_id),
  UNIQUE KEY uk_org_code (org_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='机构（部门）树';

-- 种子：机构树（1 省级 + 6 市级 + 若干区县，共 60 个机构）
INSERT INTO sys_org (id, org_code, org_name, parent_id, level) VALUES
 (1, 'JC001', '江西省政务服务中心', NULL, 1),
 (2, 'JC002', '南昌市分中心', 1, 2),
 (3, 'JC003', '九江市分中心', 1, 2),
 (4, 'JC004', '上饶市分中心', 1, 2),
 (5, 'JC005', '宜春市分中心', 1, 2),
 (6, 'JC006', '吉安市分中心', 1, 2),
 (7, 'JC007', '抚州市分中心', 1, 2);

-- 机构种子用存储过程批量生成到 60 个（区县级挂在 2~7 之下）
DELIMITER $$
CREATE PROCEDURE gen_orgs()
BEGIN
  DECLARE i INT DEFAULT 0;
  WHILE i < 53 DO
    INSERT INTO sys_org (id, org_code, org_name, parent_id, level)
    VALUES (8 + i, CONCAT('JC', LPAD(8 + i, 3, '0')),
            CONCAT('区县分中心-', 8 + i), 2 + (i % 6), 3);
    SET i = i + 1;
  END WHILE;
END$$
DELIMITER ;
CALL gen_orgs();
DROP PROCEDURE gen_orgs;

-- 管理员默认「全部数据」；普通角色默认「仅本人」
UPDATE sys_role SET data_scope = 1 WHERE role_code = 'ROLE_ADMIN';
UPDATE sys_role SET data_scope = 4 WHERE role_code IN ('ROLE_OPERATOR', 'ROLE_USER');

-- admin 归属省级机构（配合 ALL 范围）
UPDATE sys_user SET org_id = 1 WHERE username = 'admin';

-- 字段级脱敏示例：普通角色看不到手机号完整值
-- admin / 运营人员不配置 → 原样返回（字段级权限与角色数据范围正交）
INSERT INTO sys_field_permission (role_id, table_code, column_code, mask_type)
SELECT id, 'biz_order', 'phone', 2 FROM sys_role WHERE role_code = 'ROLE_USER';

INSERT INTO sys_field_permission (role_id, table_code, column_code, mask_type)
SELECT r.id, 'sys_user', 'phone', 2
  FROM sys_role r WHERE r.role_code = 'ROLE_USER'
  ON DUPLICATE KEY UPDATE mask_type = 2;
